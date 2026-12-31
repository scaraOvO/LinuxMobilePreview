//! Real Wayland nested presentation transport for completed Denial RGBA frames.
//! Single owner event-loop thread, actual protocol acknowledgements, no producer
//! of invented frames. This crate is a transport and not a Denial runtime.
use std::collections::VecDeque;
use std::ffi::{CString, c_char, c_int, c_void};
use std::io;
use std::marker::PhantomData;
use std::os::fd::{IntoRawFd, OwnedFd};
use std::ptr::NonNull;
use std::rc::Rc;
use std::time::Duration;

#[repr(C)]
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FrameId {
    pub surface_generation: u64,
    pub topology_epoch: u64,
    pub serial: u64,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Geometry {
    pub surface_generation: u64,
    pub topology_epoch: u64,
    pub width: u32,
    pub height: u32,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum TouchKind { Down, Up, Motion, Cancel }
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct TouchEvent {
    pub surface_generation:u64,
    pub topology_epoch:u64,
    pub kind:TouchKind,
    pub slot:i32,
    pub host_id:i32,
    pub time_ms:u32,
    pub x:f64,
    pub y:f64,
}
#[repr(C)]
#[derive(Clone, Copy)]
struct RawTouchEvent {
    surface_generation:u64,topology_epoch:u64,
    kind:u32,slot:i32,host_id:i32,time_ms:u32,x:f64,y:f64,
}
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Event {
    Configured(Geometry),
    /// A genuine Wayland frame callback, not scanout timing or display proof.
    FrameReady { id: FrameId, host_callback_ms: u32 },
    BufferRetired(FrameId),
    Touch(TouchEvent),
    Closed,
}
#[repr(C)] struct RawSink { _private: [u8; 0] }
#[repr(C)]
struct Callbacks {
    geometry: unsafe extern "C" fn(*mut c_void, u64, u64, c_int, c_int),
    ready: unsafe extern "C" fn(*mut c_void, FrameId, u32),
    retired: unsafe extern "C" fn(*mut c_void, FrameId),
    closed: unsafe extern "C" fn(*mut c_void),
}
unsafe extern "C" {
    fn dwp_open(name: *const c_char, generation: u64, w: c_int, h: c_int, cb: Callbacks, ctx: *mut c_void) -> *mut RawSink;
    fn dwp_open_fd(fd: c_int, generation: u64, w: c_int, h: c_int, cb: Callbacks, ctx: *mut c_void) -> *mut RawSink;
    fn dwp_dispatch(s: *mut RawSink, timeout: c_int) -> c_int;
    fn dwp_submit(s: *mut RawSink, id: FrameId, pixels: *const u8, w: c_int, h: c_int, stride: usize) -> c_int;
    fn dwp_close(s: *mut RawSink);
    fn dwp_enable_touch(s:*mut RawSink, cb:unsafe extern "C" fn(*mut c_void, RawTouchEvent), ctx:*mut c_void)->c_int;
}
#[derive(Default)]
struct Context { events: VecDeque<Event>, overflow: bool }
impl Context {
    fn push(&mut self, e: Event) {
        if self.events.len() >= 256 { self.overflow = true; return; }
        self.events.push_back(e);
    }
}
unsafe extern "C" fn configured(ctx:*mut c_void,g:u64,e:u64,w:c_int,h:c_int) {
    // SAFETY: the owner allocates a stable Context for the lifetime of the C
    // handle; all calls and callbacks occur on its single event-loop thread.
    let ctx=unsafe { &mut *ctx.cast::<Context>() };
    if w>0 && h>0 { ctx.push(Event::Configured(Geometry {surface_generation:g,topology_epoch:e,width:w as u32,height:h as u32})); }
    else {ctx.overflow=true;}
}
unsafe extern "C" fn ready(ctx:*mut c_void,id:FrameId,ms:u32) {
    // SAFETY: same stable callback context as configured().
    unsafe {&mut *ctx.cast::<Context>()}.push(Event::FrameReady{id,host_callback_ms:ms});
}
unsafe extern "C" fn retired(ctx:*mut c_void,id:FrameId) {
    // SAFETY: same stable callback context as configured().
    unsafe {&mut *ctx.cast::<Context>()}.push(Event::BufferRetired(id));
}
unsafe extern "C" fn closed(ctx:*mut c_void) {
    // SAFETY: same stable callback context as configured().
    unsafe {&mut *ctx.cast::<Context>()}.push(Event::Closed);
}
unsafe extern "C" fn touch(ctx:*mut c_void,e:RawTouchEvent) {
    // SAFETY: the sink and opt-in touch callback share the stable owner-thread
    // Context; the C event is copied by value and contains no borrowed data.
    let ctx=unsafe {&mut *ctx.cast::<Context>()};
    let kind=match e.kind {
        0=>TouchKind::Down,1=>TouchKind::Up,2=>TouchKind::Motion,3=>TouchKind::Cancel,
        _=>{ctx.overflow=true;return}
    };
    if !(0..32).contains(&e.slot)||!e.x.is_finite()||!e.y.is_finite()||e.surface_generation==0||e.topology_epoch==0 {
        ctx.overflow=true;return
    }
    ctx.push(Event::Touch(TouchEvent{surface_generation:e.surface_generation,topology_epoch:e.topology_epoch,
        kind,slot:e.slot,host_id:e.host_id,time_ms:e.time_ms,x:e.x,y:e.y}));
}
fn callbacks()->Callbacks { Callbacks{geometry:configured,ready,retired,closed} }
/// !Send and !Sync: drive this handle only from the Denial event-loop owner.
pub struct Sink { raw: NonNull<RawSink>, context:Box<Context>, _owner:PhantomData<Rc<()>> }
impl Sink {
    fn validate(g:u64,width:u32,height:u32)->io::Result<()> {
        if g==0||width==0||height==0||width>4096||height>4096 {
            return Err(io::Error::new(io::ErrorKind::InvalidInput,"invalid output dimensions or generation"));
        } Ok(())
    }
    pub fn open(name:Option<&str>,generation:u64,width:u32,height:u32)->io::Result<Self>{
        Self::validate(generation,width,height)?;
        let name=name.map(CString::new).transpose().map_err(|_|io::Error::new(io::ErrorKind::InvalidInput,"invalid Wayland display name"))?;
        let mut context=Box::<Context>::default();
        // SAFETY: stable boxed callback context; C only copies the display name
        // during open and uses the caller's event-loop thread.
        let raw=unsafe {dwp_open(name.as_ref().map_or(std::ptr::null(),|v|v.as_ptr()),generation,width as i32,height as i32,callbacks(),(&mut *context as *mut Context).cast())};
        Self::finish_open(raw,context)
    }
    pub fn open_fd(fd:OwnedFd,generation:u64,width:u32,height:u32)->io::Result<Self>{
        Self::validate(generation,width,height)?;
        let mut context=Box::<Context>::default();
        // SAFETY: C takes ownership of the connected socket descriptor.
        let raw=unsafe {dwp_open_fd(fd.into_raw_fd(),generation,width as i32,height as i32,callbacks(),(&mut *context as *mut Context).cast())};
        Self::finish_open(raw,context)
    }
    fn finish_open(raw:*mut RawSink,context:Box<Context>)->io::Result<Self>{
        let raw=NonNull::new(raw).ok_or_else(io::Error::last_os_error)?;
        Ok(Self{raw,context,_owner:PhantomData})
    }
    pub fn dispatch(&mut self,timeout:Duration)->io::Result<bool>{
        let ms=timeout.as_millis().min(i32::MAX as u128) as i32;
        // SAFETY: self.raw is a live uniquely owned C handle.
        let rc=unsafe{dwp_dispatch(self.raw.as_ptr(),ms)};
        if self.context.overflow {return Err(io::Error::other("presentation event queue overflow; rebuild transport"))}
        if rc<0 {Err(io::Error::last_os_error())}else{Ok(rc==0)}
    }
    pub fn submit(&mut self,id:FrameId,width:u32,height:u32,stride:usize,rgba:&[u8])->io::Result<()>{
        Self::validate(id.surface_generation,width,height)?;
        if stride<(width as usize)*4 || stride.checked_mul(height as usize).is_none_or(|n|n>rgba.len()) {
            return Err(io::Error::new(io::ErrorKind::InvalidInput,"invalid RGBA buffer length or stride"));
        }
        // SAFETY: byte slice covers all stride * height bytes and remains
        // borrowed until dwp_submit returns. C makes a private copy.
        let result=unsafe{dwp_submit(self.raw.as_ptr(),id,rgba.as_ptr(),width as i32,height as i32,stride)};
        if result==0 {Ok(())}else{Err(io::Error::last_os_error())}
    }
    /// Request actual host wl_seat touch events; old output-only clients
    /// retain their original C ABI and never bind the seat.
    pub fn enable_touch(&mut self)->io::Result<()>{
        // SAFETY: the stable Box outlives the live C sink.
        let rc=unsafe{dwp_enable_touch(self.raw.as_ptr(),touch,(&mut *self.context as *mut Context).cast())};
        if rc==0 {Ok(())}else{Err(io::Error::last_os_error())}
    }
    pub fn event(&mut self)->Option<Event>{self.context.events.pop_front()}
}
impl Drop for Sink {
    fn drop(&mut self){
        // SAFETY: unique live C handle, no more callbacks after close;
        // boxed context stays alive until fields are dropped.
        unsafe{dwp_close(self.raw.as_ptr())}
    }
}
