from pathlib import Path
import sys
source=Path(sys.argv[1]).resolve()
output=Path(sys.argv[2])
s=(source/'compositor/src/bin/deniald/flutter_runtime/renderer/host_gles.rs').read_text()
m=s[s.index('    pub(super) fn upload_client_rgba('):s.index('    /// Copy the completed real backing FBO')]
m=m.replace('pub(super) fn','fn')
glapi=(source/'compositor/stagecraft/src/gl_api.rs').read_text()
glapi=glapi[glapi.index('#[derive(Clone, Copy)]'):glapi.index('impl GlApi')]
import re
funcs=re.findall(r'pub (\w+):\s*(unsafe extern "system" fn\([^)]*\)(?: -> [\w]+)?),', glapi)
# build real function lookup table limited to production helper + test
needed=['get_integer_v','get_error','gen_textures','bind_texture','tex_parameter_i','tex_image_2d','delete_textures','gen_framebuffers','bind_framebuffer','framebuffer_texture_2d','check_framebuffer_status','delete_framebuffers']
g={name:ty for name,ty in funcs if name in needed}
assert len(g)==len(needed)
consts={'UNPACK_ALIGNMENT':0x0cf5,'UNPACK_ROW_LENGTH':0x0cf2,'UNPACK_SKIP_ROWS':0x0cf3,'UNPACK_SKIP_PIXELS':0x0cf4,'PIXEL_UNPACK_BUFFER_BINDING':0x88ef,'TEXTURE_BINDING_2D':0x8069,'NO_ERROR':0,'PIXEL_UNPACK_BUFFER':0x88ec,'TEXTURE_2D':0xde1,'TEXTURE_MIN_FILTER':0x2801,'TEXTURE_MAG_FILTER':0x2800,'TEXTURE_WRAP_S':0x2802,'TEXTURE_WRAP_T':0x2803,'LINEAR':0x2601,'CLAMP_TO_EDGE':0x812f,'RGBA8':0x8058,'RGBA':0x1908,'UNSIGNED_BYTE':0x1401,'INVALID_VALUE':0x501,'OUT_OF_MEMORY':0x505,'FRAMEBUFFER':0x8d40,'COLOR_ATTACHMENT0':0x8ce0,'FRAMEBUFFER_COMPLETE':0x8cd5}
out='''use std::ffi::{c_void,c_char,CString};
use std::mem;
mod gl {'''+''.join(f'pub const {k}:u32={v};' for k,v in consts.items())+'''}
#[derive(Clone,Copy)]
struct GlApi {'''+''.join(f'{n}:{ty},' for n,ty in g.items())+'''}
extern "C" { fn eglGetDisplay(d:*mut c_void)->*mut c_void; fn eglInitialize(d:*mut c_void, a:*mut i32,b:*mut i32)->u32; fn eglBindAPI(api:u32)->u32; fn eglChooseConfig(d:*mut c_void, attrs:*const i32, configs:*mut *mut c_void, size:i32,num:*mut i32)->u32; fn eglCreateContext(d:*mut c_void,c:*mut c_void, shared:*mut c_void,attrs:*const i32)->*mut c_void; fn eglMakeCurrent(d:*mut c_void,draw:*mut c_void,read:*mut c_void,c:*mut c_void)->u32; fn eglGetProcAddress(n:*const c_char)->*const c_void; }
fn get_proc_address(name:&str)->*const c_void { let s=CString::new(name).unwrap(); let p=unsafe{eglGetProcAddress(s.as_ptr())}; assert!(!p.is_null());p }
impl GlApi { fn load()->Self { unsafe { Self {'''+''.join(f'{n}:mem::transmute(get_proc_address("gl'+''.join(x.title() if x not in ['v','i','d','2d'] else x for x in n.split('_'))+'")),' for n in g)+''' } } } }
struct HostReadbackApi {
read_pixels: unsafe extern "system" fn(i32,i32,i32,i32,u32,u32,*mut c_void),
pixel_store_i: unsafe extern "system" fn(u32,i32),
bind_buffer: unsafe extern "system" fn(u32,u32),
}
impl HostReadbackApi {
'''+m+'''
fn load()->Self { unsafe { Self { read_pixels:mem::transmute(get_proc_address("glReadPixels")), pixel_store_i:mem::transmute(get_proc_address("glPixelStorei")), bind_buffer:mem::transmute(get_proc_address("glBindBuffer")) } } }
}
fn main() {
    unsafe {
       let null=std::ptr::null_mut();
       let d=eglGetDisplay(null); let (mut a,mut b)=(0,0); assert_ne!(eglInitialize(d,&mut a,&mut b),0); assert_ne!(eglBindAPI(0x30a0),0);
       let attrs=[0x3040,0x40,0x3038]; let mut c=null; let mut num=0; assert_ne!(eglChooseConfig(d,attrs.as_ptr(),&mut c,1,&mut num),0);
       let context=eglCreateContext(d,c,null,[0x3098,3,0x3038].as_ptr()); assert!(!context.is_null()); assert_ne!(eglMakeCurrent(d,null,null,context),0);
       let gl=GlApi::load(); let api=HostReadbackApi::load();
       let pixels=[255,0,0,255,0,255,0,128,0,0,255,64,0,0,0,0];
       let mut pbo=0; let mut old_texture=0; let mut fb=0;
       let gen:unsafe extern "system" fn(i32,*mut u32)=mem::transmute(get_proc_address("glGenBuffers")); 
       gen(1,&mut pbo); (api.bind_buffer)(gl::PIXEL_UNPACK_BUFFER,pbo); (api.pixel_store_i)(gl::UNPACK_ALIGNMENT,8);
       (api.pixel_store_i)(gl::UNPACK_ROW_LENGTH,9); (api.pixel_store_i)(gl::UNPACK_SKIP_ROWS,2); (api.pixel_store_i)(gl::UNPACK_SKIP_PIXELS,1);
       (gl.gen_textures)(1,&mut old_texture); (gl.bind_texture)(gl::TEXTURE_2D,old_texture);
       let tex=api.upload_client_rgba(gl,2,2,&pixels).unwrap();
       for (key,expected) in [(gl::PIXEL_UNPACK_BUFFER_BINDING,pbo as i32),(gl::UNPACK_ALIGNMENT,8),(gl::UNPACK_ROW_LENGTH,9),(gl::UNPACK_SKIP_ROWS,2),(gl::UNPACK_SKIP_PIXELS,1),(gl::TEXTURE_BINDING_2D,old_texture as i32)] {
         let mut actual=0; (gl.get_integer_v)(key,&mut actual); assert_eq!(actual,expected);
       }
       (gl.gen_framebuffers)(1,&mut fb); (gl.bind_framebuffer)(gl::FRAMEBUFFER,fb);
       (gl.framebuffer_texture_2d)(gl::FRAMEBUFFER,gl::COLOR_ATTACHMENT0,gl::TEXTURE_2D,tex,0);
       assert_eq!((gl.check_framebuffer_status)(gl::FRAMEBUFFER),gl::FRAMEBUFFER_COMPLETE);
       let mut actual=[0u8;16]; (api.read_pixels)(0,0,2,2,gl::RGBA,gl::UNSIGNED_BYTE,actual.as_mut_ptr().cast()); assert_eq!((gl.get_error)(),0);
       assert_eq!(pixels,actual); assert!(api.upload_client_rgba(gl,2,2,&pixels[..4]).is_err());
       println!("PASS: exact production upload helper, real Mesa GLES3, dirty PBO + row + skip + alignment restored; all 16 RGBA bytes verified; malformed size rejected");
    }
}
'''
# Correct C symbol spellings generated from snake_case (GetIntegerv/Parameteri/TexImage2D/etc).
for a,b in {'glGetIntegerV':'glGetIntegerv','glTexParameterI':'glTexParameteri','glTexImage2d':'glTexImage2D','glFramebufferTexture2d':'glFramebufferTexture2D'}.items(): out=out.replace(a,b)
output.write_text(out)
