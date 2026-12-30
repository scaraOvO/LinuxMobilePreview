#define _GNU_SOURCE
#include "dd_wayland.h"
#include <wayland-client.h>
#include "xdg-shell-client-protocol.h"
#ifdef DDW_ENABLE_TEXT_INPUT
#include "text-input-unstable-v3-client-protocol.h"
#endif
#include <assert.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <unistd.h>
extern ddw_server *ddw_test_create(int fd,ddw_frame_cb cb,void *ctx);
struct state {
    struct wl_compositor *compositor; struct wl_shm *shm; struct wl_output *output;
    struct wl_seat *seat; struct wl_touch *touch; struct wl_pointer *pointer;
    struct xdg_wm_base *wm; struct xdg_surface *xdg; struct xdg_toplevel *top; struct wl_surface *surface;
    
#ifdef DDW_ENABLE_TEXT_INPUT
    struct wl_keyboard *keyboard;struct zwp_text_input_manager_v3 *text_manager;struct zwp_text_input_v3 *text_input;int keymap,keyboard_enter,keyboard_leave,text_enter,text_leave,text_commits,text_done;uint32_t text_serial;char text[128];
#endif
    int configured, out_w, out_h, frames, released, downs,moves,ups,cancels; bool pointer_mode;
    int px_down,px_motion,px_up,px_enter,px_leave;
    pthread_mutex_t lock; int captured, width,height,stride; uint8_t rgba[8];
};
static void capture(void*ctx,int w,int h,int stride,const uint8_t*rgba){struct state*s=ctx;pthread_mutex_lock(&s->lock);s->captured++;s->width=w;s->height=h;s->stride=stride;memcpy(s->rgba,rgba,8);pthread_mutex_unlock(&s->lock);}
static void *run(void*arg){assert(!ddw_run(arg));return NULL;}
static void touch_down(void*d,struct wl_touch*t,uint32_t serial,uint32_t time,struct wl_surface*surf,int32_t id,wl_fixed_t x,wl_fixed_t y){(void)t;(void)serial;(void)time;struct state*s=d;assert(surf==s->surface);assert(id==5);assert(wl_fixed_to_double(x)==1.0&&wl_fixed_to_double(y)==1.0);s->downs++;}
static void touch_up(void*d,struct wl_touch*t,uint32_t ser,uint32_t time,int32_t id){(void)t;(void)ser;(void)time;assert(id==5);((struct state*)d)->ups++;}
static void touch_motion(void*d,struct wl_touch*t,uint32_t time,int32_t id,wl_fixed_t x,wl_fixed_t y){(void)t;(void)time;assert(id==5);assert(wl_fixed_to_double(x)==2.0&&wl_fixed_to_double(y)==3.0);((struct state*)d)->moves++;}
static void touch_frame(void*d,struct wl_touch*t){(void)d;(void)t;}
static void touch_cancel(void*d,struct wl_touch*t){(void)t;((struct state*)d)->cancels++;}
static const struct wl_touch_listener touch_listener={.down=touch_down,.up=touch_up,.motion=touch_motion,.frame=touch_frame,.cancel=touch_cancel};
static void pointer_enter(void*d,struct wl_pointer*p,uint32_t ser,struct wl_surface*surf,wl_fixed_t x,wl_fixed_t y){(void)p;(void)ser;struct state*s=d;assert(surf==s->surface);assert(wl_fixed_to_double(x)==1.0&&wl_fixed_to_double(y)==1.0);s->px_enter++;}
static void pointer_leave(void*d,struct wl_pointer*p,uint32_t ser,struct wl_surface*surf){(void)p;(void)ser;struct state*s=d;assert(surf==s->surface);s->px_leave++;}
static void pointer_motion(void*d,struct wl_pointer*p,uint32_t time,wl_fixed_t x,wl_fixed_t y){(void)p;(void)time;assert(wl_fixed_to_double(x)==2.0&&wl_fixed_to_double(y)==3.0);((struct state*)d)->px_motion++;}
static void pointer_button(void*d,struct wl_pointer*p,uint32_t ser,uint32_t time,uint32_t button,uint32_t state){(void)p;(void)ser;(void)time;assert(button==0x110);struct state*s=d;if(state==WL_POINTER_BUTTON_STATE_PRESSED)s->px_down++;else s->px_up++;}
static void pointer_axis(void*d,struct wl_pointer*p,uint32_t time,uint32_t axis,wl_fixed_t v){(void)d;(void)p;(void)time;(void)axis;(void)v;}
static void pointer_frame(void*d,struct wl_pointer*p){(void)d;(void)p;}
static const struct wl_pointer_listener pointer_listener={.enter=pointer_enter,.leave=pointer_leave,.motion=pointer_motion,.button=pointer_button,.axis=pointer_axis,.frame=pointer_frame};
#ifdef DDW_ENABLE_TEXT_INPUT
static void keyboard_keymap(void*d,struct wl_keyboard*k,uint32_t format,int fd,uint32_t size){(void)k;assert(format==WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1);assert(size>1000&&size<1024*1024);const char*map=mmap(NULL,size,PROT_READ,MAP_PRIVATE,fd,0);assert(map!=MAP_FAILED);assert(!strncmp(map,"xkb_keymap",10)&&map[size-1]=='\0');munmap((void*)map,size);close(fd);((struct state*)d)->keymap++;}
static void keyboard_enter(void*d,struct wl_keyboard*k,uint32_t ser,struct wl_surface*sf,struct wl_array*keys){(void)k;(void)ser;struct state*s=d;assert(sf==s->surface&&keys->size==0);s->keyboard_enter++;}
static void keyboard_leave(void*d,struct wl_keyboard*k,uint32_t ser,struct wl_surface*sf){(void)k;(void)ser;struct state*s=d;assert(sf==s->surface);s->keyboard_leave++;}
static void keyboard_key(void*d,struct wl_keyboard*k,uint32_t ser,uint32_t t,uint32_t key,uint32_t state){(void)d;(void)k;(void)ser;(void)t;(void)key;(void)state;assert(!"unexpected key");}
static void keyboard_mods(void*d,struct wl_keyboard*k,uint32_t ser,uint32_t dep,uint32_t lat,uint32_t lock,uint32_t group){(void)d;(void)k;(void)ser;assert(!dep&&!lat&&!lock&&!group);}
static void keyboard_repeat(void*d,struct wl_keyboard*k,int32_t rate,int32_t delay){(void)d;(void)k;(void)rate;(void)delay;}
static const struct wl_keyboard_listener keyboard_listener={.keymap=keyboard_keymap,.enter=keyboard_enter,.leave=keyboard_leave,.key=keyboard_key,.modifiers=keyboard_mods,.repeat_info=keyboard_repeat};
static void text_enter(void*d,struct zwp_text_input_v3*t,struct wl_surface*sf){(void)t;struct state*s=d;assert(sf==s->surface);s->text_enter++;}
static void text_leave(void*d,struct zwp_text_input_v3*t,struct wl_surface*sf){(void)t;struct state*s=d;assert(sf==s->surface);s->text_leave++;}
static void text_preedit(void*d,struct zwp_text_input_v3*t,const char*text,int32_t a,int32_t b){(void)d;(void)t;(void)text;(void)a;(void)b;}
static void text_string(void*d,struct zwp_text_input_v3*t,const char*text){(void)t;struct state*s=d;s->text_commits++;assert(text&&strlen(text)<sizeof(s->text));strcpy(s->text,text);}
static void text_delete(void*d,struct zwp_text_input_v3*t,uint32_t before,uint32_t after){(void)d;(void)t;(void)before;(void)after;}
static void text_done(void*d,struct zwp_text_input_v3*t,uint32_t serial_){(void)t;struct state*s=d;s->text_done++;s->text_serial=serial_;}
static const struct zwp_text_input_v3_listener text_listener={.enter=text_enter,.leave=text_leave,.preedit_string=text_preedit,.commit_string=text_string,.delete_surrounding_text=text_delete,.done=text_done};
#endif
static void seat_caps(void*d,struct wl_seat*seat,uint32_t caps){struct state*s=d;assert(caps&WL_SEAT_CAPABILITY_POINTER);assert(caps&WL_SEAT_CAPABILITY_TOUCH);
#ifdef DDW_ENABLE_TEXT_INPUT
assert(caps&WL_SEAT_CAPABILITY_KEYBOARD);s->keyboard=wl_seat_get_keyboard(seat);wl_keyboard_add_listener(s->keyboard,&keyboard_listener,s);
#else
assert(!(caps&WL_SEAT_CAPABILITY_KEYBOARD));
#endif
if(s->pointer_mode){s->pointer=wl_seat_get_pointer(seat);wl_pointer_add_listener(s->pointer,&pointer_listener,s);}else{s->touch=wl_seat_get_touch(seat);wl_touch_add_listener(s->touch,&touch_listener,s);}}
static void seat_name(void*d,struct wl_seat*s,const char*n){(void)d;(void)s;(void)n;}
static const struct wl_seat_listener seat_listener={seat_caps,seat_name};
static void out_geo(void*d,struct wl_output*o,int32_t x,int32_t y,int32_t pw,int32_t ph,int32_t sub,const char*make,const char*model,int32_t tr){(void)d;(void)o;(void)x;(void)y;(void)pw;(void)ph;(void)sub;(void)make;(void)model;(void)tr;}
static void out_mode(void*d,struct wl_output*o,uint32_t flags,int32_t w,int32_t h,int32_t hz){(void)o;(void)hz;if(flags&WL_OUTPUT_MODE_CURRENT){((struct state*)d)->out_w=w;((struct state*)d)->out_h=h;}}
static void out_done(void*d,struct wl_output*o){(void)d;(void)o;}
static void out_scale(void*d,struct wl_output*o,int32_t scale){(void)d;(void)o;assert(scale==1);}
static const struct wl_output_listener out_listener={.geometry=out_geo,.mode=out_mode,.done=out_done,.scale=out_scale};
static void wm_ping(void*d,struct xdg_wm_base*w,uint32_t serial){(void)d;xdg_wm_base_pong(w,serial);}
static const struct xdg_wm_base_listener wm_listener={wm_ping};
static void xdg_configure(void*d,struct xdg_surface*x,uint32_t serial){struct state*s=d;xdg_surface_ack_configure(x,serial);s->configured++;}
static const struct xdg_surface_listener xdg_listener={xdg_configure};
static void top_configure(void*d,struct xdg_toplevel*t,int32_t w,int32_t h,struct wl_array*states){(void)d;(void)t;(void)states;assert(w>0&&h>0);}
static void top_close(void*d,struct xdg_toplevel*t){(void)d;(void)t;}
static const struct xdg_toplevel_listener top_listener={.configure=top_configure,.close=top_close};
static void registry_global(void*d,struct wl_registry*r,uint32_t name,const char*iface,uint32_t ver){struct state*s=d;
    if(!strcmp(iface,"wl_compositor"))s->compositor=wl_registry_bind(r,name,&wl_compositor_interface,ver<4?ver:4);
    else if(!strcmp(iface,"wl_shm"))s->shm=wl_registry_bind(r,name,&wl_shm_interface,1);
    else if(!strcmp(iface,"wl_output")){s->output=wl_registry_bind(r,name,&wl_output_interface,ver<3?ver:3);wl_output_add_listener(s->output,&out_listener,s);}
    else if(!strcmp(iface,"wl_seat")){s->seat=wl_registry_bind(r,name,&wl_seat_interface,ver<5?ver:5);wl_seat_add_listener(s->seat,&seat_listener,s);}
    
#ifdef DDW_ENABLE_TEXT_INPUT
    else if(!strcmp(iface,"zwp_text_input_manager_v3"))s->text_manager=wl_registry_bind(r,name,&zwp_text_input_manager_v3_interface,1);
#endif
    else if(!strcmp(iface,"xdg_wm_base")){s->wm=wl_registry_bind(r,name,&xdg_wm_base_interface,1);xdg_wm_base_add_listener(s->wm,&wm_listener,s);}
}
static void registry_remove(void*d,struct wl_registry*r,uint32_t name){(void)d;(void)r;(void)name;}
static const struct wl_registry_listener registry_listener={registry_global,registry_remove};
static void surface_enter(void*d,struct wl_surface*sf,struct wl_output*o){(void)d;(void)sf;(void)o;}
static void surface_leave(void*d,struct wl_surface*sf,struct wl_output*o){(void)d;(void)sf;(void)o;}
static const struct wl_surface_listener surface_listener={.enter=surface_enter,.leave=surface_leave};
static void frame_done(void*d,struct wl_callback*cb,uint32_t time){(void)time;((struct state*)d)->frames++;wl_callback_destroy(cb);}
static const struct wl_callback_listener frame_listener={frame_done};
static void buffer_release(void*d,struct wl_buffer*b){(void)b;((struct state*)d)->released++;}
static const struct wl_buffer_listener buffer_listener={buffer_release};
static void roundtrip(struct wl_display*d){assert(wl_display_roundtrip(d)>=0);}
static void await_input(struct wl_display*d,struct state*s,bool pointer){for(int i=0;i<5;i++){roundtrip(d);if(pointer?s->px_up:s->ups)break;usleep(10000);}assert(pointer?s->px_up==1:s->ups==1);}
static void test_session(bool pointer_mode){
    struct state s={.pointer_mode=pointer_mode};assert(!pthread_mutex_init(&s.lock,NULL));
    int fds[2];assert(!socketpair(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0,fds));ddw_server*server=ddw_test_create(fds[0],capture,&s);assert(server);
    assert(!ddw_set_size(server,32,24));assert(ddw_set_size(server,0,0)==-1);
    pthread_t thread;assert(!pthread_create(&thread,NULL,run,server));struct wl_display*d=wl_display_connect_to_fd(fds[1]);assert(d);
    struct wl_registry*r=wl_display_get_registry(d);wl_registry_add_listener(r,&registry_listener,&s);roundtrip(d);roundtrip(d);assert(s.compositor&&s.shm&&s.wm&&s.seat&&s.output);assert(s.out_w==32&&s.out_h==24);
#ifdef DDW_ENABLE_TEXT_INPUT
    assert(s.keyboard&&s.text_manager);s.text_input=zwp_text_input_manager_v3_get_text_input(s.text_manager,s.seat);zwp_text_input_v3_add_listener(s.text_input,&text_listener,&s);roundtrip(d);assert(s.keymap==1);assert(ddw_text(server,"无焦点")==-1&&errno==ENODATA);
#else
    assert(ddw_text(server,"未启用")==-1&&errno==ENOTSUP);
#endif
    s.surface=wl_compositor_create_surface(s.compositor);wl_surface_add_listener(s.surface,&surface_listener,&s);s.xdg=xdg_wm_base_get_xdg_surface(s.wm,s.surface);xdg_surface_add_listener(s.xdg,&xdg_listener,&s);s.top=xdg_surface_get_toplevel(s.xdg);xdg_toplevel_add_listener(s.top,&top_listener,&s);xdg_toplevel_set_title(s.top,"Real Wayland client test");wl_surface_commit(s.surface);roundtrip(d);assert(s.configured==1);roundtrip(d);
    char name[]="/tmp/ddw-shm-XXXXXX";int fd=mkstemp(name);assert(fd>=0);unlink(name);int stride=32*4,total=stride*24;assert(!ftruncate(fd,total));uint32_t*map=mmap(NULL,total,PROT_READ|PROT_WRITE,MAP_SHARED,fd,0);assert(map!=MAP_FAILED);for(int i=0;i<32*24;i++)map[i]=0x00a1b2c3;map[1]=0x00112233;
    struct wl_shm_pool*pool=wl_shm_create_pool(s.shm,fd,total);struct wl_buffer*b=wl_shm_pool_create_buffer(pool,0,32,24,stride,WL_SHM_FORMAT_XRGB8888);wl_buffer_add_listener(b,&buffer_listener,&s);wl_shm_pool_destroy(pool);close(fd);
    struct wl_callback*frame=wl_surface_frame(s.surface);wl_callback_add_listener(frame,&frame_listener,&s);wl_surface_attach(s.surface,b,0,0);wl_surface_damage(s.surface,0,0,32,24);wl_surface_commit(s.surface);roundtrip(d);
    assert(s.frames==1&&s.released==1);
#ifdef DDW_ENABLE_TEXT_INPUT
    assert(s.keyboard_enter==1&&s.text_enter==1);assert(ddw_text(server,"未启用")==-1&&errno==ENODATA);
    zwp_text_input_v3_enable(s.text_input);roundtrip(d);assert(ddw_text(server,"未提交")==-1&&errno==ENODATA);
    zwp_text_input_v3_commit(s.text_input);roundtrip(d);assert(ddw_text(server,"\xc0\x80")==-1&&errno==EINVAL);
    assert(!ddw_text(server,"你好，青岚输入法！🙂"));for(int i=0;i<5&&!s.text_done;i++){roundtrip(d);usleep(10000);}assert(s.text_commits==1&&s.text_done==1&&s.text_serial==1&&!strcmp(s.text,"你好，青岚输入法！🙂"));
    zwp_text_input_v3_disable(s.text_input);zwp_text_input_v3_commit(s.text_input);roundtrip(d);assert(ddw_text(server,"禁用后不能送入")==-1&&errno==ENODATA);
#endif
    pthread_mutex_lock(&s.lock);assert(s.width==32&&s.height==24&&s.stride==128);const uint8_t expect[]={0xa1,0xb2,0xc3,0xff,0x11,0x22,0x33,0xff};assert(!memcmp(s.rgba,expect,8));pthread_mutex_unlock(&s.lock);
    assert(!ddw_touch(server,0,5,1,1,10));assert(!ddw_touch(server,2,5,2,3,20));assert(!ddw_touch(server,1,5,2,3,30));await_input(d,&s,pointer_mode);
    if(pointer_mode)assert(s.px_enter==1&&s.px_down==1&&s.px_motion==1&&s.px_up==1&&s.px_leave==1);else assert(s.downs==1&&s.moves==1&&s.ups==1);
    assert(!ddw_set_size(server,40,30));for(int i=0;i<5&&s.out_w!=40;i++){roundtrip(d);usleep(10000);}assert(s.out_w==40&&s.out_h==30&&s.configured>=2);
    wl_surface_attach(s.surface,NULL,0,0);wl_surface_commit(s.surface);roundtrip(d);pthread_mutex_lock(&s.lock);const uint8_t black[]={0,0,0,255};assert(!memcmp(s.rgba,black,4));pthread_mutex_unlock(&s.lock);
    
#ifdef DDW_ENABLE_TEXT_INPUT
    assert(s.text_leave==1&&s.keyboard_leave==1);assert(ddw_text(server,"失焦")==-1&&errno==ENODATA);zwp_text_input_v3_destroy(s.text_input);zwp_text_input_manager_v3_destroy(s.text_manager);wl_keyboard_release(s.keyboard);puts("PASS: valid XKB keymap FD, focus enter/leave, committed enable/disable, Chinese UTF-8+emoji commit_string/done and serial");
#endif
    wl_buffer_destroy(b);munmap(map,total);xdg_toplevel_destroy(s.top);xdg_surface_destroy(s.xdg);wl_surface_destroy(s.surface);if(s.pointer)wl_pointer_release(s.pointer);if(s.touch)wl_touch_release(s.touch);wl_seat_release(s.seat);wl_output_release(s.output);xdg_wm_base_destroy(s.wm);wl_shm_destroy(s.shm);wl_compositor_destroy(s.compositor);wl_registry_destroy(r);roundtrip(d);wl_display_disconnect(d);
    ddw_stop(server);pthread_join(thread,NULL);ddw_destroy(server);pthread_mutex_destroy(&s.lock);printf("PASS: real protocol, SHM FD, pixel mapping, frame/release, output resize, %s, unmap\n",pointer_mode?"pointer fallback":"touch input");
}
int main(void){char path[]="/tmp/ddw-existing-XXXXXX";int fd=mkstemp(path);assert(fd>=0);assert(write(fd,"sentinel",8)==8);close(fd);assert(ddw_create(path,NULL,NULL)==NULL&&errno==EADDRINUSE);fd=open(path,O_RDONLY);char b[8];assert(fd>=0&&read(fd,b,8)==8&&!memcmp(b,"sentinel",8));close(fd);unlink(path);puts("PASS: existing socket path is never overwritten or removed");test_session(false);test_session(true);return 0;}
