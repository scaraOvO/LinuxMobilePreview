#!/usr/bin/env python3
"""Real headless guest EGL/GLES pixel readback; reject software/unknown renderers."""
import ctypes as C
import os, sys
p=C.c_void_p; i=C.c_int; u=C.c_uint
egl=C.CDLL("libEGL.so.1")
gl=C.CDLL("libGLESv2.so.2")
def f(lib,name,ret,*args):
    fn=getattr(lib,name);fn.restype=ret;fn.argtypes=list(args);return fn
get_display=f(egl,"eglGetDisplay",p,p)
init=f(egl,"eglInitialize",u,p,C.POINTER(i),C.POINTER(i))
bind=f(egl,"eglBindAPI",u,u)
choose=f(egl,"eglChooseConfig",u,p,C.POINTER(i),C.POINTER(p),i,C.POINTER(i))
make_surface=f(egl,"eglCreatePbufferSurface",p,p,p,C.POINTER(i))
make_context=f(egl,"eglCreateContext",p,p,p,p,C.POINTER(i))
make_current=f(egl,"eglMakeCurrent",u,p,p,p,p)
destroy_surface=f(egl,"eglDestroySurface",u,p,p)
destroy_context=f(egl,"eglDestroyContext",u,p,p)
term=f(egl,"eglTerminate",u,p)
get_string=f(gl,"glGetString",C.c_char_p,u)
clear_color=f(gl,"glClearColor",None,*([C.c_float]*4))
clear=f(gl,"glClear",None,u)
read=f(gl,"glReadPixels",None,i,i,i,i,u,u,p)
error=f(gl,"glGetError",u)
def require(ok, label):
    if not ok: raise RuntimeError(label)
d=s=c=None
try:
    icd=os.environ.get("VK_DRIVER_FILES")
    print("Guest EGL Vulkan ICD:",icd or "(system selection)",flush=True)
    if icd: require(os.path.isfile(icd),"selected ICD manifest missing")
    try:
        fd=os.open("/dev/kgsl-3d0",os.O_RDWR|os.O_CLOEXEC)
        os.close(fd);print("KGSL device opened as guest UID",flush=True)
    except OSError as e: print("KGSL open:",e,flush=True)
    d=get_display(None);require(d and init(d,None,None),"eglInitialize failed")
    require(bind(0x30A0),"eglBindAPI failed")
    attrs=(i*11)(0x3033,1,0x3040,4,0x3024,8,0x3023,8,0x3022,8,0x3038)
    cfg=p();count=i()
    require(choose(d,attrs,C.byref(cfg),1,C.byref(count)) and count.value,"eglChooseConfig failed")
    s=make_surface(d,cfg,(i*5)(0x3057,4,0x3056,4,0x3038))
    c=make_context(d,cfg,None,(i*3)(0x3098,2,0x3038))
    require(s and c and make_current(d,s,s,c),"eglMakeCurrent failed")
    renderer=(get_string(0x1F01) or b"").decode(errors="replace")
    vendor=(get_string(0x1F00) or b"").decode(errors="replace")
    print("Guest EGL GL_VENDOR:",vendor,flush=True)
    print("Guest EGL GL_RENDERER:",renderer,flush=True)
    clear_color(1.,.25,0.,1.);clear(0x4000)
    pix=(C.c_ubyte*4)();read(0,0,1,1,0x1908,0x1401,pix)
    require(error()==0 and pix[0]>=250 and 60<=pix[1]<=68 and pix[2]<=5,"GPU pixel readback mismatch: "+str(list(pix)))
    print("Guest real render/readback:",list(pix),flush=True)
    lower=renderer.lower()
    require(not any(x in lower for x in ("llvmpipe","softpipe","lavapipe","swiftshader","software","swrast","cpu")),"software renderer")
    require(any(x in lower for x in ("adreno","turnip","mali","powervr","immortalis","radeon","geforce","intel","freedreno")),"unknown renderer; not declaring hardware")
    print("Guest hardware renderer and real pixel readback verified",flush=True)
except Exception as exc:
    print("Guest acceleration NOT verified:",exc,flush=True)
    sys.exit(1)
finally:
    if d:
        make_current(d,None,None,None)
        if c: destroy_context(d,c)
        if s: destroy_surface(d,s)
        term(d)
