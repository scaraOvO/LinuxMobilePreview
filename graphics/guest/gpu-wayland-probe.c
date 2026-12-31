/* Real GNU/Linux EGL Wayland WSI probe, GPL-3.0-only.
 * Two known opaque clears must reach the real host SHM server.
 * A local glReadPixels pass alone is not enough. */
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <wayland-client.h>
#include <wayland-egl.h>
#include "xdg-shell-client-protocol.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <stdbool.h>
#include <stdint.h>

static struct wl_compositor *compositor;
static struct xdg_wm_base *wm;
static int width=640,height=480;
static bool configured, closed;
static void registry_global(void *d,struct wl_registry *reg,uint32_t name,const char *iface,uint32_t version){
    (void)d;
    if(!strcmp(iface,"wl_compositor"))compositor=wl_registry_bind(reg,name,&wl_compositor_interface,version<4?version:4);
    if(!strcmp(iface,"xdg_wm_base"))wm=wl_registry_bind(reg,name,&xdg_wm_base_interface,1);
}
static void registry_remove(void*d,struct wl_registry*r,uint32_t n){(void)d;(void)r;(void)n;}
static const struct wl_registry_listener registry_l={registry_global,registry_remove};
static void ping(void*d,struct xdg_wm_base*b,uint32_t serial){(void)d;xdg_wm_base_pong(b,serial);}
static const struct xdg_wm_base_listener wm_l={ping};
static void configure(void*d,struct xdg_surface*s,uint32_t serial){(void)d;xdg_surface_ack_configure(s,serial);configured=true;}
static const struct xdg_surface_listener surface_l={configure};
static void top_config(void*d,struct xdg_toplevel*t,int32_t w,int32_t h,struct wl_array*states){
    (void)d;(void)t;(void)states;if(w>0&&w<=4096)width=w;if(h>0&&h<=4096)height=h;
}
static void top_close(void*d,struct xdg_toplevel*t){(void)d;(void)t;closed=true;}
static const struct xdg_toplevel_listener top_l={.configure=top_config,.close=top_close};
static void frame_done(void*d,struct wl_callback*c,uint32_t time){(void)time;*(bool*)d=true;wl_callback_destroy(c);}
static const struct wl_callback_listener frame_l={frame_done};
static bool pixel_ok(const unsigned char *a,const unsigned char *b){
    for(int i=0;i<4;i++){if(abs((int)a[i]-(int)b[i])>5)return false;}
    return true;
}
#define REQUIRE(ok,label) do{if(!(ok)){fprintf(stderr,"Guest Wayland WSI FAIL: %s (EGL error 0x%x)\n",label,eglGetError());goto finish;}}while(0)
int main(void){
    setvbuf(stdout,NULL,_IOLBF,0);
    int rc=1;
    struct wl_display *wl=wl_display_connect(NULL);
    struct wl_registry *reg=NULL;struct wl_surface *surface=NULL;
    struct xdg_surface *xdg=NULL;struct xdg_toplevel *top=NULL;
    struct wl_egl_window *native=NULL;
    EGLDisplay d=EGL_NO_DISPLAY;EGLContext c=EGL_NO_CONTEXT;EGLSurface s=EGL_NO_SURFACE;EGLConfig cfg;EGLint num;
    REQUIRE(wl,"connect actual Wayland display");
    reg=wl_display_get_registry(wl);wl_registry_add_listener(reg,&registry_l,NULL);
    REQUIRE(wl_display_roundtrip(wl)>=0&&compositor&&wm,"Wayland globals");
    xdg_wm_base_add_listener(wm,&wm_l,NULL);
    surface=wl_compositor_create_surface(compositor);
    xdg=xdg_wm_base_get_xdg_surface(wm,surface);xdg_surface_add_listener(xdg,&surface_l,NULL);
    top=xdg_surface_get_toplevel(xdg);xdg_toplevel_add_listener(top,&top_l,NULL);
    xdg_toplevel_set_title(top,"Real GPU Wayland WSI probe");xdg_toplevel_set_app_id(top,"org.denialdroid.wsi-probe");
    xdg_toplevel_set_fullscreen(top,NULL);
    wl_surface_commit(surface);
    while(!configured&&!closed){REQUIRE(wl_display_dispatch(wl)>=0,"initial configure");}
    REQUIRE(configured&&!closed,"Wayland configure");
    native=wl_egl_window_create(surface,width,height);REQUIRE(native,"Wayland EGL window");
    d=eglGetPlatformDisplay(EGL_PLATFORM_WAYLAND_KHR,wl,NULL);
    REQUIRE(d!=EGL_NO_DISPLAY&&eglInitialize(d,NULL,NULL),"Wayland EGL initialize");
    REQUIRE(eglBindAPI(EGL_OPENGL_ES_API),"bind OpenGL ES");
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    REQUIRE(eglChooseConfig(d,attrs,&cfg,1,&num)&&num>0,"EGL window config");
    EGLint ctxattrs[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE};
    c=eglCreateContext(d,cfg,EGL_NO_CONTEXT,ctxattrs);
    s=eglCreateWindowSurface(d,cfg,(EGLNativeWindowType)native,NULL);
    REQUIRE(c!=EGL_NO_CONTEXT&&s!=EGL_NO_SURFACE&&eglMakeCurrent(d,s,s,c),"real GPU Wayland EGL surface");
    const char *renderer=(const char*)glGetString(GL_RENDERER);
    printf("Guest Wayland WSI GL_RENDERER: %s\n",renderer?renderer:"(null)");
    REQUIRE(renderer&&(strstr(renderer,"Turnip")||strstr(renderer,"Adreno"))&&!strstr(renderer,"llvmpipe")&&!strstr(renderer,"lavapipe"),"actual hardware renderer required");
    glViewport(0,0,width,height);
    eglSwapInterval(d,1);
    const float colors[2][4]={{1,.25f,0,1},{0,.5f,1,1}};
    const unsigned char expected[2][4]={{255,64,0,255},{0,128,255,255}};
    for(int i=0;i<2;i++){
        bool done=false;
        struct wl_callback *cb=wl_surface_frame(surface);wl_callback_add_listener(cb,&frame_l,&done);
        glClearColor(colors[i][0],colors[i][1],colors[i][2],colors[i][3]);glClear(GL_COLOR_BUFFER_BIT);
        unsigned char rgba[4];glReadPixels(width/2,height/2,1,1,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
        REQUIRE(glGetError()==GL_NO_ERROR&&pixel_ok(rgba,expected[i]),"actual window GPU pixel before present");
        REQUIRE(eglSwapBuffers(d,s),"actual EGL Wayland swap");
        while(!done&&!closed){REQUIRE(wl_display_dispatch(wl)>=0,"actual Wayland frame feedback");}
        REQUIRE(done&&!closed,"frame callback");
        printf("Guest Wayland WSI frame %d: GPU pixel readback and real Wayland callback\n",i+1);
    }
    rc=0;
finish:
    if(d!=EGL_NO_DISPLAY){
        eglMakeCurrent(d,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        if(s!=EGL_NO_SURFACE)eglDestroySurface(d,s);
        if(c!=EGL_NO_CONTEXT)eglDestroyContext(d,c);
        eglTerminate(d);
    }
    if(native)wl_egl_window_destroy(native);
    if(top)xdg_toplevel_destroy(top);
    if(xdg)xdg_surface_destroy(xdg);
    if(surface)wl_surface_destroy(surface);
    if(wm)xdg_wm_base_destroy(wm);
    if(compositor)wl_compositor_destroy(compositor);
    if(reg)wl_registry_destroy(reg);
    if(wl){wl_display_flush(wl);wl_display_disconnect(wl);}
    return rc;
}
