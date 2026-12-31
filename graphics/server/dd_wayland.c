#define _GNU_SOURCE
#include "dd_wayland.h"
#include "fast_pixels.h"
#include <wayland-server-core.h>
#include <wayland-server-protocol.h>
#include "xdg-shell-server-protocol.h"
#ifdef DDW_ENABLE_TEXT_INPUT
#include "text-input-unstable-v3-server-protocol.h"
#include "ddw_keymap.h"
#include <sys/syscall.h>
#endif
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <sys/types.h>
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

/* Deliberately small compositor: one logical output, one focused top-level,
 * no Xwayland/popups/subsurfaces/keyboard/dmabuf/clipboard. Real wl_shm only. */
#define MAX_SIDE 4096
#define MAX_PIXELS ((size_t)MAX_SIDE*MAX_SIDE)
#define QUEUE_CAP 1024
#define CONTACT_CAP 32
#define SURFACE_CAP 64
#define MAX_BUFFER_BYTES (128u*1024u*1024u)
struct ddw_surface;
struct ddw_role {
    struct ddw_surface *surface;
    struct wl_resource *xdg, *top;
    uint32_t serial;
    bool configured, acked;
};
struct ddw_surface {
    struct ddw_server *server;
    struct wl_resource *resource;
    struct ddw_role *role;
    struct wl_list link, callbacks;
    struct wl_resource *pending_buffer;
    struct wl_listener buffer_destroy;
    bool has_attach, mapped, role_assigned;
    uint8_t *pixels;
    int width, height, scale, pending_scale, transform, pending_transform;
};
struct ddw_binding { struct wl_list link; struct wl_resource *resource; };
struct ddw_contact { bool used, pointer; int id; struct ddw_surface *surface; };
struct ddw_command { int kind, a, b; float x,y; uint32_t time; char *text; uint64_t generation; };
#ifdef DDW_ENABLE_TEXT_INPUT
struct ddw_text_input { struct wl_list link; struct wl_resource *resource; struct ddw_server *server; struct ddw_surface *focus; bool enabled; int pending; uint32_t commits; };
#endif
struct ddw_server {
    struct wl_display *display;
    struct wl_event_source *wake_source;
    struct wl_global *compositor, *output, *seat, *xdg;
    struct wl_list surfaces, output_bindings, touch_bindings, pointer_bindings;
#ifdef DDW_ENABLE_TEXT_INPUT
    struct wl_list keyboard_bindings,text_inputs;
    struct wl_global *text_manager;
    int keymap_fd; bool text_ready; uint64_t text_generation;
#endif
    struct ddw_surface *focus;
    struct ddw_contact contacts[CONTACT_CAP];
    int width,height;
    uint8_t *frame;
    ddw_frame_cb cb; void *ctx;
    pthread_mutex_t lock;
    int wake[2]; bool stopping, running;
    struct ddw_command queue[QUEUE_CAP]; size_t head, count;
    char *socket_path; dev_t socket_dev; ino_t socket_ino;
    size_t surface_count, buffer_bytes;
};
static int valid_size(int w,int h) { return w>0 && h>0 && w<=MAX_SIDE && h<=MAX_SIDE && (size_t)w*h<=MAX_PIXELS; }
static uint32_t serial(struct ddw_server *s) { return wl_display_next_serial(s->display); }
static void destroy_resource(struct wl_client *c, struct wl_resource *r) { (void)c; wl_resource_destroy(r); }
static void ignore_release(struct wl_client *c,struct wl_resource *r) {(void)c;(void)r;}
static void render(struct ddw_server *s);
static void drop_pixels(struct ddw_surface*p){if(p->pixels){p->server->buffer_bytes-=(size_t)p->width*p->height*4;free(p->pixels);p->pixels=NULL;}}
static void surface_output(struct ddw_surface*p,bool enter){struct ddw_binding*b;wl_list_for_each(b,&p->server->output_bindings,link){if(wl_resource_get_client(b->resource)!=wl_resource_get_client(p->resource))continue;if(enter)wl_surface_send_enter(p->resource,b->resource);else wl_surface_send_leave(p->resource,b->resource);}}
static void cancel_contacts(struct ddw_server *s);
static void configure(struct ddw_role *r);
static void set_focus(struct ddw_server*s,struct ddw_surface*p);

static void binding_gone(struct wl_resource *r){struct ddw_binding *b=wl_resource_get_user_data(r);if(b){wl_list_remove(&b->link);free(b);}}
static bool bind_resource(struct wl_resource *r,const void *impl,struct wl_list *list){
    struct ddw_binding *b=calloc(1,sizeof(*b));if(!b){wl_resource_post_no_memory(r);wl_resource_destroy(r);return false;}
    b->resource=r;wl_list_insert(list,&b->link);wl_resource_set_implementation(r,impl,b,binding_gone);return true;
}
static void buffer_gone(struct wl_listener *l,void *data){(void)data;struct ddw_surface *p=wl_container_of(l,p,buffer_destroy);p->pending_buffer=NULL;wl_list_remove(&l->link);wl_list_init(&l->link);}
static void clear_pending(struct ddw_surface *p){if(p->pending_buffer){wl_list_remove(&p->buffer_destroy.link);wl_list_init(&p->buffer_destroy.link);}p->pending_buffer=NULL;}
static void maybe_free_role(struct ddw_role *r){if(!r->xdg&&!r->top){if(r->surface)r->surface->role=NULL;free(r);}}
static void surface_gone(struct wl_resource *r){
    struct ddw_surface *p=wl_resource_get_user_data(r);if(!p)return;struct ddw_server *s=p->server;
    if(s->focus==p)set_focus(s,NULL);
    if(p->role){p->role->surface=NULL;maybe_free_role(p->role);p->role=NULL;}
    clear_pending(p);
    struct wl_resource *cb,*tmp;wl_resource_for_each_safe(cb,tmp,&p->callbacks){wl_resource_destroy(cb);}
    wl_list_remove(&p->link);s->surface_count--;drop_pixels(p);free(p);render(s);
}
static void frame_callback_destroyed(struct wl_resource *r){wl_list_remove(wl_resource_get_link(r));}
static void surface_attach(struct wl_client *c,struct wl_resource *r,struct wl_resource *b,int32_t x,int32_t y){
    (void)c;struct ddw_surface *p=wl_resource_get_user_data(r);clear_pending(p);p->has_attach=true;
    /* Legacy offset is not supported for this one-output top-level backend. */
    if(x||y){wl_resource_post_error(r,WL_DISPLAY_ERROR_INVALID_OBJECT,"nonzero buffer attach offsets are not supported");return;}
    if(b){p->pending_buffer=b;wl_resource_add_destroy_listener(b,&p->buffer_destroy);}
}
static void surface_damage(struct wl_client *c,struct wl_resource *r,int32_t x,int32_t y,int32_t w,int32_t h){(void)c;(void)r;(void)x;(void)y;(void)w;(void)h;}
static void surface_frame(struct wl_client *c,struct wl_resource *r,uint32_t id){
    struct ddw_surface *p=wl_resource_get_user_data(r);if(wl_list_length(&p->callbacks)>=256){wl_resource_post_no_memory(r);return;}struct wl_resource *cb=wl_resource_create(c,&wl_callback_interface,1,id);
    if(!cb){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(cb,NULL,NULL,frame_callback_destroyed);wl_list_insert(p->callbacks.prev,wl_resource_get_link(cb));
}
static void surface_region(struct wl_client *c,struct wl_resource *r,struct wl_resource *region){(void)c;(void)r;(void)region;}
static void surface_scale(struct wl_client *c,struct wl_resource *r,int32_t scale){(void)c;struct ddw_surface*p=wl_resource_get_user_data(r);if(scale<1||scale>16){wl_resource_post_error(r,WL_SURFACE_ERROR_INVALID_SCALE,"invalid buffer scale");return;}p->pending_scale=scale;}
static void surface_transform(struct wl_client *c,struct wl_resource *r,int32_t tr){(void)c;struct ddw_surface*p=wl_resource_get_user_data(r);if(tr<0||tr>7){wl_resource_post_error(r,WL_SURFACE_ERROR_INVALID_TRANSFORM,"invalid transform");return;}p->pending_transform=tr;}
/* A shm buffer is copied only on commit, guarded by libwayland's SIGBUS-safe
 * access. A pixel is native endian ARGB/XRGB8888; output is bytewise RGBA. */
static int copy_buffer(struct ddw_surface *p,struct wl_resource *r){
    struct wl_shm_buffer *b=wl_shm_buffer_get(r);if(!b){wl_resource_post_error(p->resource,WL_DISPLAY_ERROR_INVALID_OBJECT,"only wl_shm buffers are supported");return -1;}
    int w=wl_shm_buffer_get_width(b),h=wl_shm_buffer_get_height(b),stride=wl_shm_buffer_get_stride(b);
    uint32_t format=wl_shm_buffer_get_format(b);
    if(!valid_size(w,h)||stride<w*4||stride>MAX_SIDE*16||(format!=WL_SHM_FORMAT_XRGB8888&&format!=WL_SHM_FORMAT_ARGB8888)){
        wl_resource_post_error(p->resource,WL_DISPLAY_ERROR_INVALID_OBJECT,"unsupported wl_shm layout");return -1;}
    size_t bytes=(size_t)w*h*4,old=p->pixels?(size_t)p->width*p->height*4:0;
    if(bytes>MAX_BUFFER_BYTES-(p->server->buffer_bytes-old)){wl_resource_post_no_memory(p->resource);return -1;}
    bool reuse=p->pixels&&old==bytes;
    uint8_t *next=reuse?p->pixels:malloc(bytes);if(!next){wl_resource_post_no_memory(p->resource);return -1;}
    wl_shm_buffer_begin_access(b);const uint8_t *src=wl_shm_buffer_get_data(b);
    for(int y=0;y<h;y++)dd_bgra_to_rgba(next+(size_t)y*w*4,src+(size_t)y*stride,(size_t)w,format==WL_SHM_FORMAT_XRGB8888);
    wl_shm_buffer_end_access(b);if(!reuse){drop_pixels(p);p->pixels=next;p->server->buffer_bytes+=bytes;}p->width=w;p->height=h;return 0;
}
static uint32_t now_ms(void){struct timespec t={0};clock_gettime(CLOCK_MONOTONIC,&t);return (uint32_t)((uint64_t)t.tv_sec*1000+t.tv_nsec/1000000);}
static void send_callbacks(struct ddw_surface *p){struct wl_resource *cb,*tmp;wl_resource_for_each_safe(cb,tmp,&p->callbacks){wl_callback_send_done(cb,now_ms());wl_resource_destroy(cb);}}
static void surface_commit(struct wl_client *c,struct wl_resource *res){
    (void)c;struct ddw_surface*p=wl_resource_get_user_data(res);struct ddw_server*s=p->server;struct ddw_role*r=p->role;
    if(!r||!r->top){if(p->pending_buffer)wl_resource_post_error(res,WL_DISPLAY_ERROR_INVALID_OBJECT,"surface lacks xdg_toplevel role");return;}
    if(!r->configured){if(p->pending_buffer){wl_resource_post_error(r->xdg,XDG_SURFACE_ERROR_UNCONFIGURED_BUFFER,"initial commit must have no buffer");return;}configure(r);}
    bool redraw=p->has_attach||p->scale!=p->pending_scale||p->transform!=p->pending_transform;
    if(p->has_attach){
        if(p->pending_buffer){if(!r->acked){wl_resource_post_error(r->xdg,XDG_SURFACE_ERROR_UNCONFIGURED_BUFFER,"ack configure before attaching buffer");return;}if(copy_buffer(p,p->pending_buffer)<0)return;wl_buffer_send_release(p->pending_buffer);if(!p->mapped)surface_output(p,true);p->mapped=true;}
        else {if(p->mapped)surface_output(p,false);p->mapped=false;drop_pixels(p);if(s->focus==p)set_focus(s,NULL);r->configured=false;r->acked=false;}
        clear_pending(p);p->has_attach=false;
    }
    p->scale=p->pending_scale;p->transform=p->pending_transform;
    if(p->mapped&&s->focus!=p){set_focus(s,p);redraw=true;}
    if(redraw)render(s);
    send_callbacks(p);
}
static const struct wl_surface_interface surface_impl={.destroy=destroy_resource,.attach=surface_attach,.damage=surface_damage,.frame=surface_frame,.set_opaque_region=surface_region,.set_input_region=surface_region,.commit=surface_commit,.set_buffer_transform=surface_transform,.set_buffer_scale=surface_scale,.damage_buffer=surface_damage};
static void region_rect(struct wl_client*c,struct wl_resource*r,int32_t x,int32_t y,int32_t w,int32_t h){(void)c;(void)r;(void)x;(void)y;(void)w;(void)h;}
static const struct wl_region_interface region_impl={.destroy=destroy_resource,.add=region_rect,.subtract=region_rect};
static void compositor_surface(struct wl_client*c,struct wl_resource*r,uint32_t id){
    struct ddw_server*s=wl_resource_get_user_data(r);if(s->surface_count>=SURFACE_CAP){wl_resource_post_no_memory(r);return;}
    struct ddw_surface*p=calloc(1,sizeof(*p));if(!p){wl_client_post_no_memory(c);return;}
    p->resource=wl_resource_create(c,&wl_surface_interface,wl_resource_get_version(r),id);if(!p->resource){free(p);wl_client_post_no_memory(c);return;}
    p->server=s;p->scale=p->pending_scale=1;wl_list_init(&p->callbacks);wl_list_init(&p->buffer_destroy.link);p->buffer_destroy.notify=buffer_gone;
    wl_list_insert(&s->surfaces,&p->link);s->surface_count++;wl_resource_set_implementation(p->resource,&surface_impl,p,surface_gone);
}
static void compositor_region(struct wl_client*c,struct wl_resource*r,uint32_t id){(void)r;struct wl_resource*rr=wl_resource_create(c,&wl_region_interface,1,id);if(!rr){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(rr,&region_impl,NULL,NULL);}
static const struct wl_compositor_interface compositor_impl={.create_surface=compositor_surface,.create_region=compositor_region};
static void compositor_bind(struct wl_client*c,void*data,uint32_t version,uint32_t id){struct wl_resource*r=wl_resource_create(c,&wl_compositor_interface,version,id);if(!r){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(r,&compositor_impl,data,NULL);}

static void configure(struct ddw_role*r){
    if(!r||!r->top||!r->xdg||!r->surface)return;
    struct ddw_server*s=r->surface->server;
    struct wl_array states;wl_array_init(&states);uint32_t *v=wl_array_add(&states,sizeof(*v));if(v)*v=XDG_TOPLEVEL_STATE_ACTIVATED;
    xdg_toplevel_send_configure(r->top,s->width,s->height,&states);wl_array_release(&states);r->serial=serial(s);r->configured=true;xdg_surface_send_configure(r->xdg,r->serial);
}
static void role_unmap(struct ddw_role*r){if(!r||!r->surface)return;struct ddw_surface*p=r->surface;struct ddw_server*s=p->server;if(s->focus==p)set_focus(s,NULL);if(p->mapped)surface_output(p,false);p->mapped=false;drop_pixels(p);render(s);}
static void top_gone(struct wl_resource *res){struct ddw_role*r=wl_resource_get_user_data(res);if(!r)return;r->top=NULL;role_unmap(r);maybe_free_role(r);}
static void xdg_gone(struct wl_resource *res){struct ddw_role*r=wl_resource_get_user_data(res);if(!r)return;r->xdg=NULL;role_unmap(r);maybe_free_role(r);}
static void xdg_destroy(struct wl_client*c,struct wl_resource*r){struct ddw_role*role=wl_resource_get_user_data(r);if(role->top){wl_resource_post_error(r,XDG_SURFACE_ERROR_DEFUNCT_ROLE_OBJECT,"destroy toplevel before xdg_surface");return;}destroy_resource(c,r);}
static void top_parent(struct wl_client*c,struct wl_resource*r,struct wl_resource*p){(void)c;(void)r;(void)p;}
static void top_text(struct wl_client*c,struct wl_resource*r,const char*t){(void)c;(void)r;(void)t;}
static void top_menu(struct wl_client*c,struct wl_resource*r,struct wl_resource*seat,uint32_t serial_,int32_t x,int32_t y){(void)c;(void)r;(void)seat;(void)serial_;(void)x;(void)y;}
static void top_move(struct wl_client*c,struct wl_resource*r,struct wl_resource*seat,uint32_t serial_){(void)c;(void)r;(void)seat;(void)serial_;}
static void top_resize(struct wl_client*c,struct wl_resource*r,struct wl_resource*seat,uint32_t serial_,uint32_t edges){(void)c;(void)r;(void)seat;(void)serial_;(void)edges;}
static void top_size(struct wl_client*c,struct wl_resource*r,int32_t w,int32_t h){(void)c;(void)r;(void)w;(void)h;}
static void top_state(struct wl_client*c,struct wl_resource*r){(void)c;struct ddw_role*role=wl_resource_get_user_data(r);if(role->configured)configure(role);}
static void top_fullscreen(struct wl_client*c,struct wl_resource*r,struct wl_resource*out){(void)out;top_state(c,r);}
static const struct xdg_toplevel_interface top_impl={.destroy=destroy_resource,.set_parent=top_parent,.set_title=top_text,.set_app_id=top_text,.show_window_menu=top_menu,.move=top_move,.resize=top_resize,.set_max_size=top_size,.set_min_size=top_size,.set_maximized=top_state,.unset_maximized=top_state,.set_fullscreen=top_fullscreen,.unset_fullscreen=top_state,.set_minimized=ignore_release};
static void xdg_toplevel(struct wl_client*c,struct wl_resource*res,uint32_t id){struct ddw_role*r=wl_resource_get_user_data(res);if(!r->surface||r->top){wl_resource_post_error(res,XDG_SURFACE_ERROR_ALREADY_CONSTRUCTED,"role already constructed");return;}r->top=wl_resource_create(c,&xdg_toplevel_interface,1,id);if(!r->top){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(r->top,&top_impl,r,top_gone);}
static void xdg_popup(struct wl_client*c,struct wl_resource*r,uint32_t id,struct wl_resource*parent,struct wl_resource*positioner){(void)c;(void)id;(void)parent;(void)positioner;wl_resource_post_error(r,XDG_SURFACE_ERROR_NOT_CONSTRUCTED,"popups not implemented by this MVP");}
static void xdg_geometry(struct wl_client*c,struct wl_resource*r,int32_t x,int32_t y,int32_t w,int32_t h){(void)c;(void)r;(void)x;(void)y;(void)w;(void)h;}
static void xdg_ack(struct wl_client*c,struct wl_resource*res,uint32_t ser){(void)c;struct ddw_role*r=wl_resource_get_user_data(res);if(r->configured&&ser==r->serial){r->acked=true;return;}/* Old configure serials are common during resize. Only current ack authorizes mapping. */if(!r->configured||ser>r->serial)wl_resource_post_error(res,XDG_SURFACE_ERROR_INVALID_SERIAL,"unknown configure serial");}
static const struct xdg_surface_interface xdg_surface_impl={.destroy=xdg_destroy,.get_toplevel=xdg_toplevel,.get_popup=xdg_popup,.set_window_geometry=xdg_geometry,.ack_configure=xdg_ack};
static void positioner_size(struct wl_client*c,struct wl_resource*r,int32_t x,int32_t y){(void)c;(void)r;(void)x;(void)y;}
static void positioner_rect(struct wl_client*c,struct wl_resource*r,int32_t x,int32_t y,int32_t w,int32_t h){(void)c;(void)r;(void)x;(void)y;(void)w;(void)h;}
static void positioner_u(struct wl_client*c,struct wl_resource*r,uint32_t u){(void)c;(void)r;(void)u;}
static const struct xdg_positioner_interface positioner_impl={.destroy=destroy_resource,.set_size=positioner_size,.set_anchor_rect=positioner_rect,.set_anchor=positioner_u,.set_gravity=positioner_u,.set_constraint_adjustment=positioner_u,.set_offset=positioner_size};
static void wm_positioner(struct wl_client*c,struct wl_resource*r,uint32_t id){(void)r;struct wl_resource*p=wl_resource_create(c,&xdg_positioner_interface,1,id);if(!p){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(p,&positioner_impl,NULL,NULL);}
static void wm_surface(struct wl_client*c,struct wl_resource*res,uint32_t id,struct wl_resource*surface){struct ddw_surface*p=wl_resource_get_user_data(surface);if(!p||p->role_assigned){wl_resource_post_error(res,XDG_WM_BASE_ERROR_ROLE,"surface already has a role");return;}struct ddw_role*r=calloc(1,sizeof(*r));if(!r){wl_client_post_no_memory(c);return;}r->xdg=wl_resource_create(c,&xdg_surface_interface,1,id);if(!r->xdg){free(r);wl_client_post_no_memory(c);return;}r->surface=p;p->role=r;p->role_assigned=true;wl_resource_set_implementation(r->xdg,&xdg_surface_impl,r,xdg_gone);}
static void wm_pong(struct wl_client*c,struct wl_resource*r,uint32_t ser){(void)c;(void)r;(void)ser;}
static const struct xdg_wm_base_interface wm_impl={.destroy=destroy_resource,.create_positioner=wm_positioner,.get_xdg_surface=wm_surface,.pong=wm_pong};
static void wm_bind(struct wl_client*c,void*data,uint32_t version,uint32_t id){struct wl_resource*r=wl_resource_create(c,&xdg_wm_base_interface,version,id);if(!r){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(r,&wm_impl,data,NULL);}

static const struct wl_output_interface output_impl={.release=destroy_resource};
static void output_state(struct ddw_server*s,struct wl_resource*r){
    wl_output_send_geometry(r,0,0,0,0,WL_OUTPUT_SUBPIXEL_UNKNOWN,"DenialDroid","Android surface",WL_OUTPUT_TRANSFORM_NORMAL);
    wl_output_send_mode(r,WL_OUTPUT_MODE_CURRENT|WL_OUTPUT_MODE_PREFERRED,s->width,s->height,60000);
    if(wl_resource_get_version(r)>=2){wl_output_send_scale(r,1);wl_output_send_done(r);}
}
static void output_bind(struct wl_client*c,void*data,uint32_t version,uint32_t id){
    struct ddw_server*s=data;struct wl_resource*r=wl_resource_create(c,&wl_output_interface,version,id);if(!r){wl_client_post_no_memory(c);return;}if(bind_resource(r,&output_impl,&s->output_bindings)){output_state(s,r);struct ddw_surface*p;wl_list_for_each(p,&s->surfaces,link)if(p->mapped&&wl_resource_get_client(p->resource)==c)wl_surface_send_enter(p->resource,r);}
}
static void pointer_cursor(struct wl_client*c,struct wl_resource*r,uint32_t ser,struct wl_resource*surface,int32_t x,int32_t y){(void)c;(void)r;(void)ser;(void)surface;(void)x;(void)y;}
static const struct wl_pointer_interface pointer_impl={.set_cursor=pointer_cursor,.release=destroy_resource};
static const struct wl_touch_interface touch_impl={.release=destroy_resource};
static void seat_pointer(struct wl_client*c,struct wl_resource*r,uint32_t id){struct ddw_server*s=wl_resource_get_user_data(r);struct wl_resource*p=wl_resource_create(c,&wl_pointer_interface,wl_resource_get_version(r),id);if(!p){wl_client_post_no_memory(c);return;}bind_resource(p,&pointer_impl,&s->pointer_bindings);}
static void seat_touch(struct wl_client*c,struct wl_resource*r,uint32_t id){struct ddw_server*s=wl_resource_get_user_data(r);struct wl_resource*p=wl_resource_create(c,&wl_touch_interface,wl_resource_get_version(r),id);if(!p){wl_client_post_no_memory(c);return;}bind_resource(p,&touch_impl,&s->touch_bindings);}
#ifndef DDW_ENABLE_TEXT_INPUT
static void seat_keyboard(struct wl_client*c,struct wl_resource*r,uint32_t id){(void)c;(void)id;wl_resource_post_error(r,WL_SEAT_ERROR_MISSING_CAPABILITY,"keyboard unsupported; no keyboard capability advertised");}
#else
static void keyboard_enter(struct wl_resource*k,struct ddw_surface*p){struct wl_array keys;wl_array_init(&keys);uint32_t ser=serial(p->server);wl_keyboard_send_enter(k,ser,p->resource,&keys);wl_array_release(&keys);wl_keyboard_send_modifiers(k,ser,0,0,0,0);}
static const struct wl_keyboard_interface keyboard_impl={.release=destroy_resource};
static void seat_keyboard(struct wl_client*c,struct wl_resource*r,uint32_t id){
    struct ddw_server*s=wl_resource_get_user_data(r);if(s->keymap_fd<0){wl_resource_post_error(r,WL_SEAT_ERROR_MISSING_CAPABILITY,"keyboard keymap unavailable");return;}struct wl_resource*k=wl_resource_create(c,&wl_keyboard_interface,wl_resource_get_version(r),id);if(!k){wl_client_post_no_memory(c);return;}
    if(!bind_resource(k,&keyboard_impl,&s->keyboard_bindings))return;
    wl_keyboard_send_keymap(k,WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1,s->keymap_fd,sizeof(ddw_xkb_keymap));
    if(wl_resource_get_version(k)>=4)wl_keyboard_send_repeat_info(k,0,0);
    if(s->focus&&wl_resource_get_client(s->focus->resource)==c)keyboard_enter(k,s->focus);
}
static int keymap_create(void){
#ifdef SYS_memfd_create
    int fd=(int)syscall(SYS_memfd_create,"ddw-keymap",3u);if(fd<0)return -1;
    size_t pos=0;while(pos<sizeof(ddw_xkb_keymap)){ssize_t n=write(fd,ddw_xkb_keymap+pos,sizeof(ddw_xkb_keymap)-pos);if(n<0&&errno==EINTR)continue;if(n<=0){close(fd);return -1;}pos+=(size_t)n;}if(lseek(fd,0,SEEK_SET)<0||fcntl(fd,F_ADD_SEALS,F_SEAL_SEAL|F_SEAL_SHRINK|F_SEAL_GROW|F_SEAL_WRITE)<0){close(fd);return -1;}return fd;
#else
    errno=ENOSYS;return -1;
#endif
}
static void text_changed(struct ddw_server*s){bool ready=false;struct ddw_text_input*t;wl_list_for_each(t,&s->text_inputs,link)if(t->enabled&&t->focus&&t->focus==s->focus){ready=true;break;}pthread_mutex_lock(&s->lock);s->text_ready=ready;s->text_generation++;pthread_mutex_unlock(&s->lock);}
static void text_gone(struct wl_resource*r){struct ddw_text_input*t=wl_resource_get_user_data(r);if(t){struct ddw_server*s=t->server;bool enabled=t->enabled;wl_list_remove(&t->link);free(t);if(enabled)text_changed(s);}}
static void text_enable(struct wl_client*c,struct wl_resource*r){(void)c;struct ddw_text_input*t=wl_resource_get_user_data(r);if(t->focus)t->pending=1;}
static void text_disable(struct wl_client*c,struct wl_resource*r){(void)c;struct ddw_text_input*t=wl_resource_get_user_data(r);if(t->focus)t->pending=0;}
/* Surrounding text and pre-edit are deliberately not stored. Commit-only IME
 * so far; never read or persist a client's password/input contents. */
static void text_surrounding(struct wl_client*c,struct wl_resource*r,const char*text,int32_t cursor,int32_t anchor){(void)c;(void)r;(void)text;(void)cursor;(void)anchor;}
static void text_cause(struct wl_client*c,struct wl_resource*r,uint32_t cause){(void)c;(void)r;(void)cause;}
static void text_content(struct wl_client*c,struct wl_resource*r,uint32_t hint,uint32_t purpose){(void)c;(void)r;(void)hint;(void)purpose;}
static void text_cursor(struct wl_client*c,struct wl_resource*r,int32_t x,int32_t y,int32_t w,int32_t h){(void)c;(void)r;(void)x;(void)y;(void)w;(void)h;}
static void text_commit(struct wl_client*c,struct wl_resource*r){
    (void)c;struct ddw_text_input*t=wl_resource_get_user_data(r);t->commits++;
    if(!t->focus||t->focus!=t->server->focus){t->enabled=false;t->pending=-1;return;}
    if(t->pending==0)t->enabled=false;
    else if(t->pending==1){bool busy=false;struct ddw_text_input*other;wl_list_for_each(other,&t->server->text_inputs,link)if(other!=t&&other->enabled){busy=true;break;}if(!busy)t->enabled=true;}
    bool changed=t->pending>=0;t->pending=-1;if(changed)text_changed(t->server);
}
static const struct zwp_text_input_v3_interface text_impl={.destroy=destroy_resource,.enable=text_enable,.disable=text_disable,.set_surrounding_text=text_surrounding,.set_text_change_cause=text_cause,.set_content_type=text_content,.set_cursor_rectangle=text_cursor,.commit=text_commit};
static void text_get(struct wl_client*c,struct wl_resource*r,uint32_t id,struct wl_resource*seat){
    struct ddw_server*s=wl_resource_get_user_data(r);if(wl_resource_get_user_data(seat)!=s){wl_resource_post_error(r,WL_DISPLAY_ERROR_INVALID_OBJECT,"invalid seat");return;}
    if(wl_list_length(&s->text_inputs)>=256){wl_resource_post_no_memory(r);return;}
    struct ddw_text_input*t=calloc(1,sizeof(*t));if(!t){wl_client_post_no_memory(c);return;}
    t->resource=wl_resource_create(c,&zwp_text_input_v3_interface,1,id);if(!t->resource){free(t);wl_client_post_no_memory(c);return;}
    t->server=s;t->pending=-1;wl_list_insert(&s->text_inputs,&t->link);wl_resource_set_implementation(t->resource,&text_impl,t,text_gone);
    if(s->focus&&wl_resource_get_client(s->focus->resource)==c){t->focus=s->focus;zwp_text_input_v3_send_enter(t->resource,s->focus->resource);}
}
static const struct zwp_text_input_manager_v3_interface text_manager_impl={.destroy=destroy_resource,.get_text_input=text_get};
static void text_manager_bind(struct wl_client*c,void*data,uint32_t version,uint32_t id){struct wl_resource*r=wl_resource_create(c,&zwp_text_input_manager_v3_interface,version,id);if(!r){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(r,&text_manager_impl,data,NULL);}
static void send_text(struct ddw_server*s,const char*text,uint64_t generation){if(generation!=s->text_generation)return;struct ddw_text_input*t;wl_list_for_each(t,&s->text_inputs,link){if(t->enabled&&t->focus&&t->focus==s->focus){zwp_text_input_v3_send_commit_string(t->resource,text);zwp_text_input_v3_send_done(t->resource,t->commits);break;}}}
#endif
static const struct wl_seat_interface seat_impl={.get_pointer=seat_pointer,.get_keyboard=seat_keyboard,.get_touch=seat_touch,.release=destroy_resource};
static void seat_bind(struct wl_client*c,void*data,uint32_t version,uint32_t id){struct wl_resource*r=wl_resource_create(c,&wl_seat_interface,version,id);if(!r){wl_client_post_no_memory(c);return;}wl_resource_set_implementation(r,&seat_impl,data,NULL);wl_seat_send_capabilities(r,WL_SEAT_CAPABILITY_POINTER|WL_SEAT_CAPABILITY_TOUCH
#ifdef DDW_ENABLE_TEXT_INPUT
    |(((struct ddw_server*)data)->keymap_fd>=0?WL_SEAT_CAPABILITY_KEYBOARD:0)
#endif
);if(version>=2)wl_seat_send_name(r,"denialdroid-seat");}
static bool binding_client(struct ddw_binding*b,struct ddw_surface*p){return p&&wl_resource_get_client(b->resource)==wl_resource_get_client(p->resource);}
static void ptr_frame(struct wl_resource*r){if(wl_resource_get_version(r)>=5)wl_pointer_send_frame(r);}
static void cancel_contacts(struct ddw_server*s){
    for(int i=0;i<CONTACT_CAP;i++){struct ddw_contact*t=&s->contacts[i];if(!t->used)continue;struct ddw_binding*b;
        if(t->pointer){wl_list_for_each(b,&s->pointer_bindings,link){if(binding_client(b,t->surface)){wl_pointer_send_button(b->resource,serial(s),now_ms(),0x110,WL_POINTER_BUTTON_STATE_RELEASED);wl_pointer_send_leave(b->resource,serial(s),t->surface->resource);ptr_frame(b->resource);}}}
        else {wl_list_for_each(b,&s->touch_bindings,link){if(binding_client(b,t->surface))wl_touch_send_cancel(b->resource);}for(int j=i+1;j<CONTACT_CAP;j++)if(s->contacts[j].used&&!s->contacts[j].pointer&&s->contacts[j].surface==t->surface)s->contacts[j].used=false;}
        t->used=false;
    }
}
static void set_focus(struct ddw_server*s,struct ddw_surface*p){
    if(s->focus==p)return;
    cancel_contacts(s);
#ifdef DDW_ENABLE_TEXT_INPUT
    struct ddw_surface*old=s->focus;struct ddw_binding*b;struct ddw_text_input*t;
    if(old){wl_list_for_each(b,&s->keyboard_bindings,link)if(binding_client(b,old))wl_keyboard_send_leave(b->resource,serial(s),old->resource);
        wl_list_for_each(t,&s->text_inputs,link)if(t->focus==old){zwp_text_input_v3_send_leave(t->resource,old->resource);t->focus=NULL;t->enabled=false;t->pending=-1;}}
    if(p){wl_list_for_each(b,&s->keyboard_bindings,link)if(binding_client(b,p))keyboard_enter(b->resource,p);
        wl_list_for_each(t,&s->text_inputs,link)if(wl_resource_get_client(t->resource)==wl_resource_get_client(p->resource)){t->focus=p;t->enabled=false;t->pending=-1;zwp_text_input_v3_send_enter(t->resource,p->resource);}}
#endif
    s->focus=p;
#ifdef DDW_ENABLE_TEXT_INPUT
    text_changed(s);
#endif
}
static void send_touch(struct ddw_server*s,struct ddw_command*c){
    if(c->a==3){cancel_contacts(s);return;}struct ddw_contact*t=NULL;for(int i=0;i<CONTACT_CAP;i++)if(s->contacts[i].used&&s->contacts[i].id==c->b){t=&s->contacts[i];break;}
    if(c->a==0){if(t||!s->focus||!s->focus->mapped)return;struct ddw_surface*p=s->focus;int w=p->width,h=p->height;if(p->transform&1){int tmp=w;w=h;h=tmp;}
        if(c->x<0||c->y<0||c->x>=w/p->scale||c->y>=h/p->scale)return;
        for(int i=0;i<CONTACT_CAP;i++)if(!s->contacts[i].used){t=&s->contacts[i];break;}
        if(!t)return;
        bool has_touch=false,has_pointer=false;struct ddw_binding*b;wl_list_for_each(b,&s->touch_bindings,link)if(binding_client(b,p))has_touch=true;wl_list_for_each(b,&s->pointer_bindings,link)if(binding_client(b,p))has_pointer=true;
        if(!has_touch&&!has_pointer)return;
        if(!has_touch){for(int i=0;i<CONTACT_CAP;i++)if(s->contacts[i].used&&s->contacts[i].pointer)return;}
        *t=(struct ddw_contact){true,!has_touch,c->b,p};
    }
    if(!t)return;
    struct ddw_binding*b;struct ddw_surface*p=t->surface;wl_fixed_t x=wl_fixed_from_double(c->x),y=wl_fixed_from_double(c->y);
    if(t->pointer){wl_list_for_each(b,&s->pointer_bindings,link){if(!binding_client(b,p))continue;struct wl_resource*r=b->resource;
        if(c->a==0){wl_pointer_send_enter(r,serial(s),p->resource,x,y);wl_pointer_send_button(r,serial(s),c->time,0x110,WL_POINTER_BUTTON_STATE_PRESSED);}
        else if(c->a==1){wl_pointer_send_button(r,serial(s),c->time,0x110,WL_POINTER_BUTTON_STATE_RELEASED);wl_pointer_send_leave(r,serial(s),p->resource);}
        else wl_pointer_send_motion(r,c->time,x,y);
        ptr_frame(r);
    }}else{wl_list_for_each(b,&s->touch_bindings,link){if(!binding_client(b,p))continue;struct wl_resource*r=b->resource;
        if(c->a==0)wl_touch_send_down(r,serial(s),c->time,p->resource,c->b,x,y);else if(c->a==1)wl_touch_send_up(r,serial(s),c->time,c->b);else wl_touch_send_motion(r,c->time,c->b,x,y);wl_touch_send_frame(r);
    }}if(c->a==1)t->used=false;
}
/* Render the foreground top level at output origin; larger buffers are
 * clipped, smaller buffers leave black. No fake decorations or app UI.
 * Wayland transforms express the buffer-to-surface rotation/reflection. */
static void render(struct ddw_server*s){
    if(!s->frame||!s->cb)return;
    if(!s->focus){struct ddw_surface*p;wl_list_for_each(p,&s->surfaces,link)if(p->mapped){set_focus(s,p);break;}}
    size_t n=(size_t)s->width*s->height;
    struct ddw_surface*p=s->focus;
    if(p&&p->mapped&&p->pixels&&p->scale==1&&p->transform==0&&p->width==s->width&&p->height==s->height){
        dd_opaque_rgba(s->frame,p->pixels,n);
        s->cb(s->ctx,s->width,s->height,s->width*4,s->frame);return;
    }
    dd_black_rgba(s->frame,n);
    if(p&&p->pixels&&p->mapped){int w=p->width,h=p->height,scale=p->scale,tr=p->transform;int dw=(tr&1?h:w)/scale,dh=(tr&1?w:h)/scale;
        if(dw>s->width)dw=s->width;
        if(dh>s->height)dh=s->height;
        for(int y=0;y<dh;y++)for(int x=0;x<dw;x++){
            int u=x*scale,v=y*scale,bx,by;switch(tr&3){case 1:bx=w-1-v;by=u;break;case 2:bx=w-1-u;by=h-1-v;break;case 3:bx=v;by=h-1-u;break;default:bx=u;by=v;break;}if(tr&4)bx=w-1-bx;
            size_t src=((size_t)by*w+bx)*4,dst=((size_t)y*s->width+x)*4;
            /* ARGB8888 is premultiplied: compositing on black preserves R/G/B. */memcpy(s->frame+dst,p->pixels+src,3);
        }
    }
    s->cb(s->ctx,s->width,s->height,s->width*4,s->frame);
}
static void apply_size(struct ddw_server*s,int w,int h){if(s->width==w&&s->height==h)return;uint8_t*f=malloc((size_t)w*h*4);if(!f)return;cancel_contacts(s);free(s->frame);s->frame=f;s->width=w;s->height=h;struct ddw_binding*b;wl_list_for_each(b,&s->output_bindings,link)output_state(s,b->resource);struct ddw_surface*p;wl_list_for_each(p,&s->surfaces,link)if(p->role&&p->role->configured)configure(p->role);render(s);}
static void wake(struct ddw_server*s){char c=1;ssize_t n;do{n=write(s->wake[1],&c,1);}while(n<0&&errno==EINTR);}
static int wake_handler(int fd,uint32_t mask,void*data){(void)mask;struct ddw_server*s=data;char buf[128];while(read(fd,buf,sizeof(buf))>0){}
    for(;;){pthread_mutex_lock(&s->lock);if(s->stopping){pthread_mutex_unlock(&s->lock);wl_display_terminate(s->display);return 0;}if(!s->count){pthread_mutex_unlock(&s->lock);return 0;}struct ddw_command c=s->queue[s->head];s->head=(s->head+1)%QUEUE_CAP;s->count--;pthread_mutex_unlock(&s->lock);if(c.kind==0)apply_size(s,c.a,c.b);else if(c.kind==1)send_touch(s,&c);
#ifdef DDW_ENABLE_TEXT_INPUT
    else if(c.kind==2){send_text(s,c.text,c.generation);free(c.text);}
#endif
}
}
static int enqueue(struct ddw_server*s,struct ddw_command c){if(!s){errno=EINVAL;return -1;}pthread_mutex_lock(&s->lock);if(s->stopping){pthread_mutex_unlock(&s->lock);errno=ESHUTDOWN;return -1;}
#ifdef DDW_ENABLE_TEXT_INPUT
    if(c.kind==2){if(!s->text_ready){pthread_mutex_unlock(&s->lock);errno=ENODATA;return -1;}c.generation=s->text_generation;}
#endif
    if(s->count==QUEUE_CAP){pthread_mutex_unlock(&s->lock);errno=EAGAIN;return -1;}s->queue[(s->head+s->count)%QUEUE_CAP]=c;s->count++;pthread_mutex_unlock(&s->lock);wake(s);return 0;}
int ddw_set_size(ddw_server*s,int w,int h){if(!valid_size(w,h)){errno=EINVAL;return -1;}return enqueue(s,(struct ddw_command){.kind=0,.a=w,.b=h});}
int ddw_touch(ddw_server*s,int action,int id,float x,float y,uint32_t time){if(action<0||action>3||id<0||!isfinite(x)||!isfinite(y)||fabsf(x)>MAX_SIDE*16||fabsf(y)>MAX_SIDE*16){errno=EINVAL;return -1;}return enqueue(s,(struct ddw_command){.kind=1,.a=action,.b=id,.x=x,.y=y,.time=time});}
int ddw_text(ddw_server*s,const char*text){
#ifndef DDW_ENABLE_TEXT_INPUT
    (void)s;(void)text;errno=ENOTSUP;return -1;
#else
    if(!s||!text){errno=EINVAL;return -1;}if(s->keymap_fd<0){errno=ENOTSUP;return -1;}size_t n=strnlen(text,4001);if(!n||n>4000){errno=EINVAL;return -1;}
    /* Strict UTF-8 validation: no truncated, overlong, surrogate or out-of-range sequence. */
    const unsigned char*b=(const unsigned char*)text;for(size_t i=0;i<n;){uint32_t u=b[i++];int k=0;uint32_t min=0;if(u<0x80)continue;else if(u>=0xc2&&u<=0xdf){u&=31;k=1;min=0x80;}else if(u>=0xe0&&u<=0xef){u&=15;k=2;min=0x800;}else if(u>=0xf0&&u<=0xf4){u&=7;k=3;min=0x10000;}else{errno=EINVAL;return -1;}if(i+(size_t)k>n){errno=EINVAL;return -1;}while(k--){if((b[i]&0xc0)!=0x80){errno=EINVAL;return -1;}u=(u<<6)|(b[i++]&63);}if(u<min||u>0x10ffff||(u>=0xd800&&u<=0xdfff)){errno=EINVAL;return -1;}}
    char*copy=strdup(text);if(!copy)return -1;struct ddw_command c={.kind=2,.text=copy};if(enqueue(s,c)){free(copy);return -1;}return 0;
#endif
}
void ddw_stop(ddw_server*s){if(!s)return;pthread_mutex_lock(&s->lock);s->stopping=true;pthread_mutex_unlock(&s->lock);if(s->wake[1]>=0)wake(s);}
static void cleanup_socket(struct ddw_server*s){if(s->socket_path){struct stat st;if(!lstat(s->socket_path,&st)&&S_ISSOCK(st.st_mode)&&st.st_dev==s->socket_dev&&st.st_ino==s->socket_ino)unlink(s->socket_path);free(s->socket_path);s->socket_path=NULL;}}
static int add_socket(struct ddw_server*s,const char*path){
    struct sockaddr_un addr={.sun_family=AF_UNIX};if(!path||path[0]!='/'||strlen(path)>=sizeof(addr.sun_path)){errno=EINVAL;return -1;}
    /* Reject any existing entry; bind also rejects a concurrent creator. */
    struct stat st;if(lstat(path,&st)==0){errno=EADDRINUSE;return -1;}if(errno!=ENOENT)return -1;
    char *name=strdup(path);if(!name)return -1;
    char parent[sizeof(addr.sun_path)];strcpy(parent,path);char*slash=strrchr(parent,'/');if(slash==parent)slash[1]='\0';else *slash='\0';
    if(stat(parent,&st)||!S_ISDIR(st.st_mode)||st.st_uid!=geteuid()||(st.st_mode&0077)){free(name);errno=EACCES;return -1;}
    int fd=socket(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC|SOCK_NONBLOCK,0);if(fd<0){free(name);return -1;}strcpy(addr.sun_path,path);
    if(bind(fd,(struct sockaddr*)&addr,sizeof(addr))<0){int e=errno;close(fd);free(name);errno=e;return -1;}
    if(lstat(path,&st)||!S_ISSOCK(st.st_mode)){int e=errno?errno:EIO;close(fd);free(name);errno=e;return -1;}
    s->socket_path=name;s->socket_dev=st.st_dev;s->socket_ino=st.st_ino;
    if(chmod(path,0600)||listen(fd,16)||wl_display_add_socket_fd(s->display,fd)<0){int e=errno?errno:EIO;close(fd);cleanup_socket(s);errno=e;return -1;}
    return 0;
}
static ddw_server *create_common(ddw_frame_cb cb,void*ctx){
    struct ddw_server*s=calloc(1,sizeof(*s));if(!s)return NULL;s->wake[0]=s->wake[1]=-1;
#ifdef DDW_ENABLE_TEXT_INPUT
    s->keymap_fd=-1;
#endif
    s->width=640;s->height=480;s->cb=cb;s->ctx=ctx;
    if(pthread_mutex_init(&s->lock,NULL)){free(s);errno=EIO;return NULL;}
    wl_list_init(&s->surfaces);wl_list_init(&s->output_bindings);wl_list_init(&s->touch_bindings);wl_list_init(&s->pointer_bindings);
#ifdef DDW_ENABLE_TEXT_INPUT
    wl_list_init(&s->keyboard_bindings);wl_list_init(&s->text_inputs);s->keymap_fd=keymap_create();
#endif
    s->frame=malloc((size_t)s->width*s->height*4);s->display=wl_display_create();if(!s->frame||!s->display)goto fail;
    if(pipe2(s->wake,O_CLOEXEC|O_NONBLOCK))goto fail;
    s->wake_source=wl_event_loop_add_fd(wl_display_get_event_loop(s->display),s->wake[0],WL_EVENT_READABLE,wake_handler,s);if(!s->wake_source)goto fail;
    if(wl_display_init_shm(s->display))goto fail;
    s->compositor=wl_global_create(s->display,&wl_compositor_interface,4,s,compositor_bind);s->output=wl_global_create(s->display,&wl_output_interface,3,s,output_bind);s->seat=wl_global_create(s->display,&wl_seat_interface,5,s,seat_bind);s->xdg=wl_global_create(s->display,&xdg_wm_base_interface,1,s,wm_bind);
    if(!s->compositor||!s->output||!s->seat||!s->xdg)goto fail;
#ifdef DDW_ENABLE_TEXT_INPUT
    if(s->keymap_fd>=0){s->text_manager=wl_global_create(s->display,&zwp_text_input_manager_v3_interface,1,s,text_manager_bind);if(!s->text_manager)goto fail;}
#endif
    return s;
fail: {int e=errno?errno:ENOMEM;ddw_destroy(s);errno=e;return NULL;}
}
ddw_server *ddw_create(const char*path,ddw_frame_cb cb,void*ctx){ddw_server*s=create_common(cb,ctx);if(!s)return NULL;if(add_socket(s,path)){int e=errno;ddw_destroy(s);errno=e;return NULL;}return s;}
int ddw_run(ddw_server*s){if(!s){errno=EINVAL;return -1;}pthread_mutex_lock(&s->lock);if(s->running){pthread_mutex_unlock(&s->lock);errno=EBUSY;return -1;}s->running=true;bool stop=s->stopping;pthread_mutex_unlock(&s->lock);if(!stop){render(s);wl_display_run(s->display);}pthread_mutex_lock(&s->lock);s->running=false;s->stopping=true;pthread_mutex_unlock(&s->lock);return 0;}
void ddw_destroy(ddw_server*s){if(!s)return;s->cb=NULL;if(s->display)wl_display_destroy_clients(s->display);if(s->wake_source)wl_event_source_remove(s->wake_source);if(s->display)wl_display_destroy(s->display);if(s->wake[0]>=0)close(s->wake[0]);if(s->wake[1]>=0)close(s->wake[1]);cleanup_socket(s);free(s->frame);
#ifdef DDW_ENABLE_TEXT_INPUT
    if(s->keymap_fd>=0)close(s->keymap_fd);
    for(size_t i=0;i<s->count;i++)free(s->queue[(s->head+i)%QUEUE_CAP].text);
#endif
    pthread_mutex_destroy(&s->lock);free(s);}
#ifdef DDW_TEST
/* Test-only same-process transport, not exposed in the app library. */
ddw_server *ddw_test_create(int client_fd,ddw_frame_cb cb,void*ctx){ddw_server*s=create_common(cb,ctx);if(!s)return NULL;if(!wl_client_create(s->display,client_fd)){ddw_destroy(s);return NULL;}return s;}
#endif
