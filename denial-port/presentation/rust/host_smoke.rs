use denial_host_presentation::{Sink,Event,FrameId};
use std::ffi::{c_void,c_int};
use std::os::fd::{IntoRawFd,OwnedFd};
use std::os::unix::net::UnixStream;
use std::time::Duration;
unsafe extern "C" {
    fn ddw_test_create(fd:c_int,cb:unsafe extern "C" fn(*mut c_void,c_int,c_int,c_int,*const u8),ctx:*mut c_void)->*mut c_void;
    fn ddw_run(s:*mut c_void)->c_int;
    fn ddw_stop(s:*mut c_void);
    fn ddw_destroy(s:*mut c_void);
    fn ddw_set_size(s:*mut c_void,w:c_int,h:c_int)->c_int;
}
unsafe extern "C" fn capture(_: *mut c_void,w:c_int,h:c_int,_:c_int,p:*const u8){
    assert!(w>0&&h>0&&!p.is_null());
}
fn main(){
    let (server,client)=UnixStream::pair().unwrap();
    // Test only: same genuine Wayland server included in Android, over
    // Unix socketpair because host sandbox does not allow bind().
    let ptr=unsafe{ddw_test_create(server.into_raw_fd(),capture,std::ptr::null_mut())};
    assert!(!ptr.is_null());
    assert_eq!(unsafe{ddw_set_size(ptr,32,24)},0);
    let address=ptr as usize;
    let t=std::thread::spawn(move||assert_eq!(unsafe{ddw_run(address as *mut c_void)},0));
    let mut sink=Sink::open_fd(OwnedFd::from(client),8,32,24).unwrap();
    let Event::Configured(g)=sink.event().expect("actual xdg configure") else {panic!("unexpected event")};
    assert_eq!((g.surface_generation,g.width,g.height),(8,32,24));
    let id=FrameId{surface_generation:8,topology_epoch:g.topology_epoch,serial:1};
    let mut rgba=vec![0u8;32*24*4];
    for px in rgba.chunks_exact_mut(4){px.copy_from_slice(&[1,2,3,255]);}
    // Test fixture pattern, not a Denial desktop.
    sink.submit(id,32,24,32*4,&rgba).unwrap();
    let mut ready=false;let mut retired=false;
    for _ in 0..100 {
        assert!(sink.dispatch(Duration::from_millis(50)).unwrap());
        while let Some(e)=sink.event(){match e {
            Event::FrameReady{id:got,..}=>{assert_eq!(id,got);ready=true},
            Event::BufferRetired(got)=>{assert_eq!(id,got);retired=true},
            _=>{},
        }}
        if ready&&retired {break}
    }
    assert!(ready&&retired);
    drop(sink);
    unsafe{ddw_stop(ptr)};
    t.join().unwrap();
    unsafe{ddw_destroy(ptr)};
    println!("PASS actual Rust wrapper → guest Wayland sink → real compositor protocol: configure/frame/release");
}
