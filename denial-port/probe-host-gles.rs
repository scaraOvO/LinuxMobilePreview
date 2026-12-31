#![allow(dead_code)]
//! Focused test adapter for the exact upstream host_gles.rs helper. Real
//! Mesa EGLContext/procedure addresses and actual GL textures/FBO/pixels;
//! no Flutter engine, DRM, dummy GL or synthetic compositor output. The
//! small descriptor/cleanup shim avoids linking the entire deniald binary.
extern crate self as smithay;
extern crate self as denial_core;
use std::{error::Error, ffi::{c_char,c_void}, mem, ptr};
#[path="topology.rs"] pub mod topology;
#[path="host_output.rs"] pub mod host_output;
use topology::{PixelSize,OutputId,RenderViewId};
#[path="gl_api.rs"] mod gl_api;
use gl_api::GlApi;
#[path="host_gles.rs"] mod host_gles;
use host_gles::{HostReadbackApi,create_host_gles_target};

#[link(name="EGL")]
unsafe extern "C" {
    fn eglGetProcAddress(name:*const c_char)->*const c_void;
    fn eglGetPlatformDisplay(platform:u32, native:*mut c_void,attrs:*const isize)->*mut c_void;
    fn eglInitialize(display:*mut c_void,major:*mut i32,minor:*mut i32)->u32;
    fn eglBindAPI(api:u32)->u32;
    fn eglChooseConfig(display:*mut c_void,attrs:*const i32,config:*mut *mut c_void,config_size:i32,count:*mut i32)->u32;
    fn eglCreateContext(display:*mut c_void,config:*mut c_void,share:*mut c_void,attrs:*const i32)->*mut c_void;
    fn eglCreatePbufferSurface(display:*mut c_void,config:*mut c_void,attrs:*const i32)->*mut c_void;
    fn eglMakeCurrent(display:*mut c_void,draw:*mut c_void,read:*mut c_void,context:*mut c_void)->u32;
    fn eglDestroyContext(display:*mut c_void,context:*mut c_void)->u32;
    fn eglDestroySurface(display:*mut c_void,surface:*mut c_void)->u32;
    fn eglTerminate(display:*mut c_void)->u32;
    fn eglGetError()->u32;
}
/// The original GlApi and host_gles.rs load their exact GLES signatures from
/// this EGL resolver; in test it is the genuine system eglGetProcAddress.
pub mod backend { pub mod egl { pub unsafe fn get_proc_address(name:&str)->*const std::ffi::c_void { let c=std::ffi::CString::new(name).unwrap(); unsafe { crate::eglGetProcAddress(c.as_ptr()) } } } }
use backend::egl::get_proc_address;
// API constants used by the exact source module, from GLES3 headers.
mod gl {
    pub const TEXTURE_2D:u32=0x0de1; pub const TEXTURE_MIN_FILTER:u32=0x2801; pub const TEXTURE_MAG_FILTER:u32=0x2800;
    pub const TEXTURE_WRAP_S:u32=0x2802; pub const TEXTURE_WRAP_T:u32=0x2803; pub const NEAREST:u32=0x2600; pub const CLAMP_TO_EDGE:u32=0x812f;
    pub const RGBA8:u32=0x8058; pub const RGBA:u32=0x1908; pub const UNSIGNED_BYTE:u32=0x1401;
    pub const FRAMEBUFFER:u32=0x8d40; pub const COLOR_ATTACHMENT0:u32=0x8ce0; pub const DEPTH_STENCIL_ATTACHMENT:u32=0x821a;
    pub const RENDERBUFFER:u32=0x8d41; pub const DEPTH24_STENCIL8:u32=0x88f0; pub const FRAMEBUFFER_COMPLETE:u32=0x8cd5;
    pub const SAMPLES:u32=0x80a9; pub const STENCIL_BITS:u32=0x0d57; pub const NO_ERROR:u32=0; pub const SCISSOR_TEST:u32=0x0c11;
    pub const COLOR_BUFFER_BIT:u32=0x4000;
}
// Only data/layout adapter types used by actual allocation helper. Every GL
// object name and pixel comes from real EGL below, never from this shim.
#[allow(dead_code)]struct EGLDisplayHandle;
#[allow(dead_code)]struct OutputRenderTargetPool<'a>{output_id:OutputId,render_view_id:RenderViewId,configuration_generation:u64,size:PixelSize,_marker:std::marker::PhantomData<&'a ()>}
#[allow(dead_code)]struct GlTarget{output_id:OutputId,render_view_id:RenderViewId,configuration_generation:u64,size:PixelSize,buffer_index:usize,gl_backed:bool,scanout_image:usize,render_image:usize,scanout_texture:u32,scanout_framebuffer:u32,render_texture:u32,render_framebuffer:u32,gl_format:u32,gamut:Option<[f32;9]>,pq_white:f32,copied:Option<()>}
fn destroy_targets(gl:GlApi,_display:&EGLDisplayHandle,targets:&mut Vec<GlTarget>){ for t in targets.drain(..) { assert_eq!(t.scanout_image,0);assert_eq!(t.render_image,0);unsafe { if t.scanout_framebuffer!=0 {(gl.delete_framebuffers)(1,&t.scanout_framebuffer)} if t.scanout_texture!=0 {(gl.delete_textures)(1,&t.scanout_texture)} } } }
fn main()->Result<(),Box<dyn Error>> { unsafe {
    let display=eglGetPlatformDisplay(0x31dd,ptr::null_mut(),[0x3038isize].as_ptr()); assert!(!display.is_null(),"real EGL_PLATFORM_SURFACELESS: {:#x}",eglGetError());
    let mut major=0;let mut minor=0;assert_ne!(eglInitialize(display,&mut major,&mut minor),0,"eglInitialize: {:#x}",eglGetError());
    assert_ne!(eglBindAPI(0x30a0),0); // EGL_OPENGL_ES_API
    let attrs=[0x3033,1,0x3040,0x40,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3038];
    let mut config=ptr::null_mut();let mut count=0;assert_ne!(eglChooseConfig(display,attrs.as_ptr(),&mut config,1,&mut count),0);assert!(count>0);
    let context=eglCreateContext(display,config,ptr::null_mut(),[0x3098,3,0x3038].as_ptr());assert!(!context.is_null(),"eglCreateContext: {:#x}",eglGetError());
    let surface=eglCreatePbufferSurface(display,config,[0x3057,1,0x3056,1,0x3038].as_ptr());assert!(!surface.is_null());assert_ne!(eglMakeCurrent(display,surface,surface,context),0);
    let get_string:unsafe extern "system" fn(u32)->*const u8=mem::transmute(get_proc_address("glGetString"));let renderer=std::ffi::CStr::from_ptr(get_string(0x1f01).cast()).to_string_lossy();println!("Real EGL {}.{}; GLES renderer: {}",major,minor,renderer);
    let gl=GlApi::load()?;let api=HostReadbackApi::load()?;let mut depth=0;(gl.gen_renderbuffers)(1,&mut depth);(gl.bind_renderbuffer)(gl::RENDERBUFFER,depth);(gl.renderbuffer_storage)(gl::RENDERBUFFER,gl::DEPTH24_STENCIL8,2,2);
    let pool=OutputRenderTargetPool{output_id:OutputId(1),render_view_id:RenderViewId::for_output(OutputId(1)).unwrap(),configuration_generation:4,size:PixelSize::new(2,2),_marker:std::marker::PhantomData};
    let target=create_host_gles_target(gl,&EGLDisplayHandle,&pool,0,depth)?;
    let cc:unsafe extern "system" fn(f32,f32,f32,f32)=mem::transmute(get_proc_address("glClearColor"));let clear:unsafe extern "system" fn(u32)=mem::transmute(get_proc_address("glClear"));
    (gl.bind_framebuffer)(gl::FRAMEBUFFER,target.render_framebuffer);(gl.enable)(gl::SCISSOR_TEST);(gl.scissor)(0,0,2,1);cc(1.,0.,0.,1.);clear(gl::COLOR_BUFFER_BIT);(gl.scissor)(0,1,2,1);cc(0.,0.,1.,1.);clear(gl::COLOR_BUFFER_BIT);(gl.disable)(gl::SCISSOR_TEST);
    let frame=api.read(gl,target.render_framebuffer,target.size,7,4)?;assert_eq!(frame.rgba,vec![255,0,0,255,255,0,0,255,0,0,255,255,0,0,255,255]);assert_eq!(frame.stride,8);assert_eq!((frame.surface_generation,frame.topology_epoch),(7,4));
    destroy_targets(gl,&EGLDisplayHandle,&mut vec![target]);(gl.delete_renderbuffers)(1,&depth);assert_ne!(eglMakeCurrent(display,ptr::null_mut(),ptr::null_mut(),ptr::null_mut()),0);eglDestroySurface(display,surface);eglDestroyContext(display,context);eglTerminate(display);
    println!("PASS: real GL RGBA8 FBO allocation + stencil attachment + exact 2x2 glReadPixels + generation and native Denial scanout row preservation");
    Ok(())
}}
