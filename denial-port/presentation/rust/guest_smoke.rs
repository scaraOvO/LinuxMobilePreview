//! Optional genuine Wayland protocol smoke client, not the Denial desktop.
//! Runs as an ordinary GNU/Linux client inside the guest and exits after two
//! actual buffer retirements. This pattern is explicitly a test fixture.
use denial_host_presentation::{Sink,Event,FrameId};
use std::time::Duration;
fn main()->Result<(), Box<dyn std::error::Error>>{
    let mut sink=Sink::open(None,1,640,480)?;
    let mut geometry=None;
    for _ in 0..100 {
        while let Some(e)=sink.event(){
            if let Event::Configured(g)=e {geometry=Some(g);}
        }
        if geometry.is_some(){break;}
        if !sink.dispatch(Duration::from_millis(100))?{return Err("host closed".into())}
    }
    let g=geometry.ok_or("no real xdg configure")?;
    println!("Real Wayland configure: {}x{} epoch {}",g.width,g.height,g.topology_epoch);
    for serial in 1..=2 {
        let mut pixels=vec![0u8;g.width as usize*g.height as usize*4];
        for (i,px) in pixels.chunks_exact_mut(4).enumerate(){
            let x=(i%g.width as usize) as u32;
            let y=(i/g.width as usize) as u32;
            px.copy_from_slice(&[(x*255/g.width) as u8,(y*255/g.height) as u8,(serial*90) as u8,255]);
        }
        let id=FrameId{surface_generation:g.surface_generation,topology_epoch:g.topology_epoch,serial};
        sink.submit(id,g.width,g.height,g.width as usize*4,&pixels)?;
        let(mut ready,mut retired)=(false,false);
        for _ in 0..100{
            if !sink.dispatch(Duration::from_millis(100))? {return Err("host closed during smoke".into())}
            while let Some(e)=sink.event(){match e {
                Event::FrameReady{id:got,..} if got==id=>ready=true,
                Event::BufferRetired(got) if got==id=>retired=true,
                Event::Configured(_)=>return Err("host resized; restart smoke".into()),
                _=>{}
            }}
            if ready&&retired {break}
        }
        if !ready||!retired{return Err("actual Wayland acknowledgement timed out".into())}
        println!("Frame {}: real frame-ready and buffer-release received",serial);
    }
    Ok(())
}
