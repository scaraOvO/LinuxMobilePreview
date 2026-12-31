#!/usr/bin/env python3
"""Isolated executable test of actual upstream-patched clock/arbiter/queue code.
Runs without Flutter or pretending that host Android frames were produced.
Full compositor must still be built separately and verified on-device.
"""
import pathlib, subprocess, sys, tempfile
src = pathlib.Path(sys.argv[1]) / "compositor/src/bin/deniald/flutter_runtime"
clock = (src / "engine_session.rs").read_text()
clock = clock[clock.index("pub(super) struct HostTimedVsyncClock"):clock.index("#[cfg(test)]")]
clock = clock.replace("pub(super)", "pub")
scheduler = (src.parent / "frame_scheduler.rs").read_text()
def exact_struct(name, start):
    anchor = start + name
    position = scheduler.index(anchor)
    derive = scheduler.rfind("#[derive", 0, position)
    stop = scheduler.index("\n}", position) + 2
    return scheduler[derive:stop].replace("pub(super)", "pub").replace("pub(crate)", "pub")
types = (
    "#[derive(Clone, Copy, Debug, Eq, PartialEq)] pub struct OutputId(pub u64);\n"
    + "mod frame_scheduler { use super::*; "
    + exact_struct("FrameTick", "pub(super) struct ") + "\n"
    + exact_struct("FrameCursor", "pub(crate) enum ") + "\n"
    + exact_struct("OutputFrameRequest", "pub(super) struct ") + "}\n"
    + "use frame_scheduler::OutputFrameRequest;\n"
)
producer = (src / "renderer/texture.rs").read_text()
producer = producer[producer.index("#[repr(u8)]\n#[derive(Clone, Copy, Debug, Eq, PartialEq)]\npub(in crate::flutter_runtime) enum FlutterProducerState"):producer.index("#[derive(Clone)]\npub(crate) struct ExternalTextureFrame")]
producer = producer.replace("pub(in crate::flutter_runtime)", "pub")
queue = (src / "output_pipeline.rs").read_text()
queue = queue[queue.index("#[derive(Clone, Copy, Debug, Eq, PartialEq)]\npub(super) enum VsyncRegistration"):queue.index("\n}",queue.index("pub(super) fn take_all(&mut self) -> VecDeque<isize>"))+2].replace("pub(super)", "pub")
tests = r"""
#[test]
fn real_host_authorization_respects_pending_baton_and_target() {
    let t = Instant::now();
    let interval = Duration::from_millis(16);
    let mut clock = HostTimedVsyncClock::new(t);
    let output=OutputId(1);
    let mut q = PendingVsyncBatons::default();
    assert_eq!(q.register(10), VsyncRegistration::Accepted);
    assert!(clock.next_request(t,interval,output,false,true).unwrap().is_none());
    assert!(clock.next_request(t,interval,output,true,false).unwrap().is_none());
    assert_eq!(q.peek_next(),Some(10)); // blocked request is still pending
    let frame=clock.next_request(t,interval,output,true,true).unwrap().unwrap();
    assert_eq!(frame.tick.output, output);
    assert_eq!(frame.tick.sequence,1);
    assert_eq!(frame.dirty_serial,1);
    assert_eq!(frame.tick.render_deadline,t);
    assert_eq!(frame.tick.presentation_target,t+interval);
    assert!(frame.must_present);
    assert_eq!(q.take_next(),Some(10));
    assert!(clock.next_request(t,interval,output,true,true).unwrap().is_none());
    let frame2=clock.next_request(t+interval,interval,output,true,true).unwrap().unwrap();
    assert_eq!(frame2.dirty_serial,2);
}
#[test]
fn pending_queue_remains_bounded_during_backpressure() {
    let mut q=PendingVsyncBatons::default();
    for i in 0..MAX_PENDING_VSYNC_BATONS { assert_eq!(q.register(i as isize),VsyncRegistration::Accepted); }
    assert_eq!(q.register(0),VsyncRegistration::Duplicate);
    assert_eq!(q.register(999),VsyncRegistration::AtCapacity);
    assert_eq!(q.peek_next(),Some(0));
    assert_eq!(q.take_all().len(),MAX_PENDING_VSYNC_BATONS);
}
#[test]
fn texture_work_survives_backpressure_and_stale_acknowledgment() {
    let mut clock=HostTimedVsyncClock::new(Instant::now());
    clock.stage_textures([10,11]);
    assert_eq!(clock.begin_textures(1),vec![10,11]);
    clock.stage_textures([11,12]);
    clock.complete_textures(1);
    assert_eq!(clock.begin_textures(2),vec![11,12]);
    clock.stage_textures([13]);
    clock.retry_unacknowledged();
    assert_eq!(clock.begin_textures(3),vec![11,12,13]);
    clock.complete_textures(2);
    clock.retry_unacknowledged();
    assert_eq!(clock.begin_textures(4),vec![11,12,13]);
    clock.complete_textures(4);
    assert!(clock.begin_textures(5).is_empty());
}
#[test]
fn producer_reservation_never_steals_active_raster() {
    let p=ProducerArbiter::new();
    assert!(p.try_request());
    assert!(p.begin_raster());
    assert!(!p.expire_request());
    p.begin_present();
    assert!(!p.expire_request());
    p.finish();
    assert!(p.try_request());
    assert!(p.expire_request());
}
"""
import re
full=(src/"output_pipeline.rs").read_text()
cap=re.search(r"const MAX_PENDING_VSYNC_BATONS:\s*usize\s*=\s*(\d+);",full)
if not cap:
    full=(src.parent/"flutter_runtime.rs").read_text()
    cap=re.search(r"const MAX_PENDING_VSYNC_BATONS:\s*usize\s*=\s*(\d+);",full)
assert cap, "Missing upstream queue capacity"
with tempfile.TemporaryDirectory() as d:
    p = pathlib.Path(d)
    (p/"clock.rs").write_text("use std::{mem, collections::{VecDeque,BTreeSet}, time::{Instant,Duration}, sync::atomic::{AtomicU8,Ordering}};\n"+f"const MAX_PENDING_VSYNC_BATONS: usize = {cap[1]};\n"+types+clock+producer+queue+tests)
    subprocess.run(["rustc","--edition=2024","--test",str(p/"clock.rs"),"-o",str(p/"clock-tests")],check=True)
    subprocess.run([str(p/"clock-tests"),"--nocapture"],check=True)
