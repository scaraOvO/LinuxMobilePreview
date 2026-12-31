//! Guest host-presentation adapter for the genuine deniald output broker.
//!
//! This is an opt-in event-loop building block, not a startup path. The owner
//! must create the real HostPresented frontend, live EGL context, Flutter
//! runtime/targets and call this module rather than KMS output_scheduler.
#![allow(dead_code)]
use crate::flutter_runtime::{FlutterRuntime, ReadyOutputFrame};
use crate::host_present_transport::{Event, FrameId, Geometry, Sink, TouchEvent};
use denial_core::host_output::HostOutput;
use denial_core::topology::OutputId;
use std::collections::BTreeMap;
use std::error::Error;
use std::io;
use std::time::Duration;

#[derive(Clone, Copy, Debug)]
struct Mapping {
    wayland: Geometry,
    denial_epoch: u64,
    output: OutputId,
}
impl Mapping {
    fn from_host(wayland: Geometry, host: &HostOutput) -> Option<Self> {
        let (_, plan) = host.render_plan()?;
        let g = host.geometry();
        if g.surface_generation!=wayland.surface_generation
            || plan.target_size.width!=wayland.width
            || plan.target_size.height!=wayland.height
            || !host.accepts_present(g.surface_generation,plan.configuration_generation) { return None; }
        Some(Self {wayland,denial_epoch:plan.configuration_generation,output:plan.output_id})
    }
    fn accepts(self,host:&HostOutput,frame:&ReadyOutputFrame)->bool{
        let Some(rgba)=frame.host_rgba.as_ref() else {return false};
        frame.output_id==self.output && frame.configuration_generation==self.denial_epoch
            && rgba.surface_generation==self.wayland.surface_generation
            && rgba.topology_epoch==self.denial_epoch
            && rgba.size.width==self.wayland.width && rgba.size.height==self.wayland.height
            && host.accepts_present(rgba.surface_generation,rgba.topology_epoch)
            && frame.fence.is_none() && frame.direct.is_none()
    }
}
struct Flight {
    id: FrameId,
    frame: ReadyOutputFrame,
    ready_ms: Option<u32>,
    retired: bool,
}
pub(crate) enum HostPresentationEvent {
    /// Apply actual geometry to the upstream frontend and renderer before
    /// calling map_geometry. Old pool references must first be drained.
    Geometry(Geometry),
    /// Wayland frame callback observed; actual presentation time is UNKNOWN.
    /// Frame contents/readback allocation have been dropped after submit;
    /// remaining metadata/feedback is passed to the future host event loop.
    Complete {frame:ReadyOutputFrame,host_callback_ms:u32,current:bool},
    Touch(TouchEvent),
    Closed,
}
#[derive(Debug,Clone,Copy,PartialEq,Eq)]
pub(crate) enum Submit { Idle, Deferred, Submitted, DroppedStale }
pub(crate) struct HostPresenter {
    sink: Sink,
    geometry: Option<Geometry>,
    map: Option<Mapping>,
    pending: Option<ReadyOutputFrame>,
    flight: BTreeMap<u64, Flight>,
    serial: u64,
}
impl HostPresenter {
    pub(crate) fn new(sink:Sink)->Self{
        Self{sink,geometry:None,map:None,pending:None,flight:BTreeMap::new(),serial:0}
    }
    /// Negotiate the real host output before constructing an engine pool.
    pub(crate) fn negotiate(&mut self, timeout: Duration) -> Result<Geometry, Box<dyn Error>> {
        let start=std::time::Instant::now();
        while start.elapsed()<timeout {
            self.sink.dispatch(timeout.saturating_sub(start.elapsed()).min(Duration::from_millis(100)))?;
            while let Some(event)=self.sink.event(){
                match event {
                    Event::Configured(geometry)=>self.geometry=Some(geometry),
                    Event::Closed=>return Err("host closed before configure".into()),
                    _=>return Err("host frame callback before first submission".into()),
                }
            }
            if let Some(geometry)=self.geometry {return Ok(geometry)}
        }
        Err("host did not configure within timeout".into())
    }
    pub(crate) fn enable_touch(&mut self)->io::Result<()> { self.sink.enable_touch() }
    pub(crate) fn drained(&self)->bool{self.pending.is_none()&&self.flight.is_empty()}
    /// Only after outstanding references are drained and the *real* Denial
    /// frontend topology/targets reflect the new configure.
    pub(crate) fn map_geometry(&mut self,host:&HostOutput)->Result<(),Box<dyn Error>>{
        if !self.drained(){return Err("host presentation pools still have outstanding frames".into())}
        self.map=Some(Mapping::from_host(self.geometry.ok_or("no Wayland configure")?,host).ok_or("Wayland geometry and Denial plan differ")?);
        Ok(())
    }
    pub(crate) fn dispatch(&mut self,runtime:&FlutterRuntime,host:&HostOutput,timeout:Duration)->Result<Vec<HostPresentationEvent>,Box<dyn Error>>{
        self.sink.dispatch(timeout)?;
        let mut events=Vec::new();
        while let Some(event)=self.sink.event(){
            match event{
                Event::Configured(geometry)=>{
                    self.geometry=Some(geometry);
                    self.map=None;
                    events.push(HostPresentationEvent::Geometry(geometry));
                },
                Event::FrameReady{id,host_callback_ms}=>{
                    let f=self.flight.get_mut(&id.serial).ok_or("untracked Wayland frame callback")?;
                    if f.id!=id||f.ready_ms.is_some(){return Err("duplicate/stale Wayland frame callback".into())}
                    f.ready_ms=Some(host_callback_ms);
                },
                Event::BufferRetired(id)=>{
                    let f=self.flight.get_mut(&id.serial).ok_or("untracked Wayland buffer release")?;
                    if f.id!=id||f.retired{return Err("duplicate/stale Wayland release".into())}
                    runtime.release_output(f.frame.output_id,f.frame.index)?;
                    f.retired=true;
                },
                Event::Touch(touch)=>{
                    if self.map.is_some_and(|m|m.wayland.surface_generation==touch.surface_generation
                        && m.wayland.topology_epoch==touch.topology_epoch
                        && host.accepts_present(touch.surface_generation,m.denial_epoch)) {
                        events.push(HostPresentationEvent::Touch(touch));
                    }
                },
                Event::Closed=>{self.map=None;events.push(HostPresentationEvent::Closed)}
            }
        }
        let complete:Vec<u64>=self.flight.iter().filter_map(|(&serial,f)| (f.retired&&f.ready_ms.is_some()).then_some(serial)).collect();
        for serial in complete{
            let f=self.flight.remove(&serial).ok_or("lost published frame")?;
            let current=host.accepts_present(f.id.surface_generation,f.frame.configuration_generation);
            events.push(HostPresentationEvent::Complete{frame:f.frame,host_callback_ms:f.ready_ms.ok_or("missing callback")?,current});
        }
        Ok(events)
    }
    fn reclaim_stale(runtime:&FlutterRuntime,frame:ReadyOutputFrame)->Result<(),Box<dyn Error>>{
        // Only synchronous host-owned readback is safe here. Do not retire
        // a native DMABUF frame or pending GPU fence from a different backend.
        if frame.host_rgba.is_none()||frame.fence.is_some()||frame.direct.is_some(){return Err("cannot reclaim a foreign/native GPU frame in host presenter".into())}
        // Same Pending->publish->release repair path tested by upstream
        // repair_repaint_preserves_scene_revision_after_discarded_ready_frame.
        // No compositor feedback or presentation event is emitted.
        runtime.publish_output(&frame)?;
        runtime.release_output(frame.output_id,frame.index)?;
        Ok(())
    }
    pub(crate) fn discard_pending(&mut self,runtime:&FlutterRuntime)->Result<(),Box<dyn Error>>{
        if let Some(frame)=self.pending.take(){Self::reclaim_stale(runtime,frame)?;}
        Ok(())
    }
    pub(crate) fn submit_next(&mut self,runtime:&mut FlutterRuntime,host:&HostOutput)->Result<Submit,Box<dyn Error>>{
        let Some(map)=self.map else {return Ok(Submit::Deferred)};
        if self.pending.is_none(){
            self.pending=runtime.take_ready_frame(|id|id==map.output);
        }
        let Some(frame)=self.pending.as_ref() else {return Ok(Submit::Idle)};
        if !map.accepts(host,frame){
            self.discard_pending(runtime)?;
            return Ok(Submit::DroppedStale);
        }
        let pixels=frame.host_rgba.as_ref().ok_or("host RGBA missing")?;
        let serial=self.serial.checked_add(1).ok_or("presentation serial overflow")?;
        let id=FrameId{surface_generation:map.wayland.surface_generation,topology_epoch:map.wayland.topology_epoch,serial};
        match self.sink.submit(id,pixels.size.width,pixels.size.height,pixels.stride,&pixels.rgba){
            Ok(())=>{},
            Err(e) if e.kind()==io::ErrorKind::WouldBlock=>return Ok(Submit::Deferred),
            Err(e) if e.raw_os_error()==Some(libc::ESTALE)=>{
                self.map=None;self.discard_pending(runtime)?;return Ok(Submit::DroppedStale);
            },
            Err(e)=>return Err(e.into()),
        }
        let mut frame=self.pending.take().ok_or("pending output disappeared")?;
        // The sink made an actual private SHM copy. Keep the broker's
        // output ownership until real wl_buffer.release; no fake KMS fence.
        runtime.publish_output(&frame)?;
        frame.host_rgba.take();
        self.serial=serial;
        self.flight.insert(serial,Flight{id,frame,ready_ms:None,retired:false});
        Ok(Submit::Submitted)
    }
    /// Caller MUST use on normal shutdown or fatal transport errors before
    /// replacing/destroying the Flutter buffer pools. Sink destruction first
    /// closes the client connection and its private copied pixels; only then
    /// are outstanding upstream CPU-readback references reclaimed.
    pub(crate) fn shutdown(mut self,runtime:&FlutterRuntime)->Result<(),Box<dyn Error>>{
        let pending=self.pending.take();let flight=std::mem::take(&mut self.flight);
        drop(self.sink);
        if let Some(frame)=pending{Self::reclaim_stale(runtime,frame)?;}
        for (_,f) in flight{if !f.retired{runtime.release_output(f.frame.output_id,f.frame.index)?;}}
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use denial_core::host_output::HostSurfaceGeometry;
    use denial_core::topology::PixelSize;
    #[test]
    fn sink_epoch_is_not_confused_with_actual_denial_topology_epoch() {
        let host=HostOutput::new(HostSurfaceGeometry{
            surface_generation:3,size:PixelSize::new(640,480),scale_120:120,refresh_millihz:60000
        }).unwrap();
        let mapping=Mapping::from_host(Geometry{
            surface_generation:3,topology_epoch:17,width:640,height:480
        },&host).unwrap();
        assert_eq!(mapping.wayland.topology_epoch,17);
        assert_eq!(mapping.denial_epoch,host.snapshot().epoch);
        assert_ne!(mapping.wayland.topology_epoch,mapping.denial_epoch);
        assert!(Mapping::from_host(Geometry{surface_generation:2,topology_epoch:17,width:640,height:480},&host).is_none());
        assert!(Mapping::from_host(Geometry{surface_generation:3,topology_epoch:17,width:480,height:640},&host).is_none());
    }
}
