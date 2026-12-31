#define _GNU_SOURCE
#include "denial_present.h"
#include <wayland-client.h>
#include "xdg-shell-client-protocol.h"
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>
#include <stdio.h>

#define SLOT_COUNT 2
#define TOUCH_COUNT 32
#define MAX_SIZE 4096
#define MAX_SLOT_BYTES ((size_t)MAX_SIZE*MAX_SIZE*4)
struct dwp_slot {
    struct dwp_sink *s;
    struct wl_buffer *buffer;
    uint8_t *map;
    size_t bytes;
    int width,height;
    bool busy;
    dwp_frame_id id;
};
struct dwp_contact {
    bool used;
    int32_t host_id;
    uint32_t time_ms;
    double x,y;
};
struct dwp_sink {
    struct wl_display *display;
    struct wl_registry *registry;
    struct wl_compositor *compositor;
    struct wl_shm *shm;
    struct xdg_wm_base *wm;
    struct wl_surface *surface;
    struct xdg_surface *xdg;
    struct xdg_toplevel *top;
    struct wl_callback *sync,*frame;
    uint32_t comp_name,shm_name,wm_name,seat_name,seat_version;
    struct wl_seat *seat;
    struct wl_touch *touch;
    dwp_touch_cb touch_cb;
    void *touch_ctx;
    struct dwp_contact contacts[TOUCH_COUNT];
    bool globals_ready,configured,closed,frame_allowed,has_xrgb;
    int width,height,pending_width,pending_height;
    uint64_t generation,epoch,last_serial;
    dwp_frame_id frame_id;
    dwp_callbacks cb;
    void *ctx;
    struct dwp_slot slots[SLOT_COUNT];
};
static bool valid_size(int w,int h){return w>0&&h>0&&w<=MAX_SIZE&&h<=MAX_SIZE;}
static int64_t nowms(void){
    struct timespec t;if(clock_gettime(CLOCK_MONOTONIC,&t)!=0)return 0;
    return (int64_t)t.tv_sec*1000+t.tv_nsec/1000000;
}
static void emit_touch(dwp_sink*s,int index,uint32_t kind){
    struct dwp_contact *c=&s->contacts[index];
    if(s->touch_cb)s->touch_cb(s->touch_ctx,(dwp_touch_event){
        s->generation,s->epoch,kind,index,c->host_id,c->time_ms,c->x,c->y
    });
}
static void cancel_touch(dwp_sink*s){
    for(int i=0;i<TOUCH_COUNT;i++)if(s->contacts[i].used){
        emit_touch(s,i,DWP_TOUCH_CANCEL);
        s->contacts[i].used=false;
    }
}
static int touch_index(dwp_sink*s,int32_t id){
    for(int i=0;i<TOUCH_COUNT;i++)if(s->contacts[i].used&&s->contacts[i].host_id==id)return i;
    return -1;
}
static void touch_down(void*data,struct wl_touch*t,uint32_t serial,uint32_t time,struct wl_surface*surface,int32_t id,wl_fixed_t x,wl_fixed_t y){
    (void)t;(void)serial;dwp_sink*s=data;
    if(s->closed||!s->configured||surface!=s->surface||touch_index(s,id)>=0)return;
    for(int i=0;i<TOUCH_COUNT;i++)if(!s->contacts[i].used){
        s->contacts[i]=(struct dwp_contact){true,id,time,wl_fixed_to_double(x),wl_fixed_to_double(y)};
        emit_touch(s,i,DWP_TOUCH_DOWN);return;
    }
}
static void touch_up(void*data,struct wl_touch*t,uint32_t serial,uint32_t time,int32_t id){
    (void)t;(void)serial;dwp_sink*s=data;int i=touch_index(s,id);if(i<0)return;
    s->contacts[i].time_ms=time;emit_touch(s,i,DWP_TOUCH_UP);s->contacts[i].used=false;
}
static void touch_motion(void*data,struct wl_touch*t,uint32_t time,int32_t id,wl_fixed_t x,wl_fixed_t y){
    (void)t;dwp_sink*s=data;int i=touch_index(s,id);if(i<0)return;
    s->contacts[i].time_ms=time;s->contacts[i].x=wl_fixed_to_double(x);s->contacts[i].y=wl_fixed_to_double(y);
    emit_touch(s,i,DWP_TOUCH_MOTION);
}
static void touch_frame(void*data,struct wl_touch*t){(void)data;(void)t;}
static void touch_cancel(void*data,struct wl_touch*t){(void)t;cancel_touch(data);}
static const struct wl_touch_listener touch_l={.down=touch_down,.up=touch_up,.motion=touch_motion,.frame=touch_frame,.cancel=touch_cancel};
static void release_touch(dwp_sink*s,bool notify){
    if(notify)cancel_touch(s);
    if(s->touch){
        if(wl_touch_get_version(s->touch)>=WL_TOUCH_RELEASE_SINCE_VERSION)wl_touch_release(s->touch);
        else wl_touch_destroy(s->touch);
        s->touch=NULL;
    }
}
static void release_seat(dwp_sink*s,bool notify){
    release_touch(s,notify);
    if(s->seat){
        if(wl_seat_get_version(s->seat)>=WL_SEAT_RELEASE_SINCE_VERSION)wl_seat_release(s->seat);
        else wl_seat_destroy(s->seat);
        s->seat=NULL;
    }
}
static void seat_caps(void*data,struct wl_seat*seat,uint32_t caps){
    dwp_sink*s=data;
    if(!s->touch_cb||!(caps&WL_SEAT_CAPABILITY_TOUCH)){release_touch(s,true);return;}
    if(!s->touch){
        s->touch=wl_seat_get_touch(seat);
        if(s->touch)wl_touch_add_listener(s->touch,&touch_l,s);
    }
}
static void seat_label(void*data,struct wl_seat*seat,const char*label){(void)data;(void)seat;(void)label;}
static const struct wl_seat_listener seat_l={.capabilities=seat_caps,.name=seat_label};
static void bind_seat(dwp_sink*s){
    if(!s->touch_cb||s->seat||!s->seat_name)return;
    // wl_touch shape/orientation start at v6. Bind v5 at most because those
    // extra coordinates are not supported by this first touch bridge.
    s->seat=wl_registry_bind(s->registry,s->seat_name,&wl_seat_interface,s->seat_version<5?s->seat_version:5);
    if(s->seat)wl_seat_add_listener(s->seat,&seat_l,s);
}
int dwp_enable_touch(dwp_sink*s,dwp_touch_cb cb,void*ctx){
    if(!s||!cb||s->closed||s->touch_cb){errno=EINVAL;return -1;}
    s->touch_cb=cb;s->touch_ctx=ctx;bind_seat(s);return 0;
}
static void signal_close(dwp_sink*s){
    if(s->closed)return;
    cancel_touch(s);
    s->closed=true;
    if(s->cb.closed)s->cb.closed(s->ctx);
}
static void format(void *data,struct wl_shm *shm,uint32_t fmt){
    (void)shm;dwp_sink*s=data;if(fmt==WL_SHM_FORMAT_XRGB8888)s->has_xrgb=true;
}
static const struct wl_shm_listener shm_l={.format=format};
static void ping(void *data,struct xdg_wm_base *wm,uint32_t serial){(void)data;xdg_wm_base_pong(wm,serial);}
static const struct xdg_wm_base_listener wm_l={.ping=ping};
static void global(void *data,struct wl_registry*r,uint32_t name,const char *interface,uint32_t version){
    dwp_sink*s=data;
    if(!strcmp(interface,wl_compositor_interface.name)&&!s->compositor){
        s->comp_name=name;s->compositor=wl_registry_bind(r,name,&wl_compositor_interface,version<4?version:4);
    }else if(!strcmp(interface,wl_shm_interface.name)&&!s->shm){
        s->shm_name=name;s->shm=wl_registry_bind(r,name,&wl_shm_interface,1);
        if(s->shm)wl_shm_add_listener(s->shm,&shm_l,s);
    }else if(!strcmp(interface,xdg_wm_base_interface.name)&&!s->wm){
        s->wm_name=name;s->wm=wl_registry_bind(r,name,&xdg_wm_base_interface,1);
        if(s->wm)xdg_wm_base_add_listener(s->wm,&wm_l,s);
    }else if(!strcmp(interface,wl_seat_interface.name)&&!s->seat_name&&version){
        s->seat_name=name;s->seat_version=version;bind_seat(s);
    }
}
static void global_remove(void*data,struct wl_registry*r,uint32_t name){
    (void)r;dwp_sink*s=data;
    if(name==s->comp_name||name==s->shm_name||name==s->wm_name)signal_close(s);
    if(name==s->seat_name){release_seat(s,true);s->seat_name=0;s->seat_version=0;}
}
static const struct wl_registry_listener reg_l={.global=global,.global_remove=global_remove};
static void sync_done(void*data,struct wl_callback*cb,uint32_t serial){
    (void)serial;dwp_sink*s=data;wl_callback_destroy(cb);s->sync=NULL;s->globals_ready=true;
}
static const struct wl_callback_listener sync_l={.done=sync_done};
static void top_configure(void*data,struct xdg_toplevel*top,int32_t w,int32_t h,struct wl_array*states){
    (void)top;(void)states;dwp_sink*s=data;
    s->pending_width=w>0?w:s->width;s->pending_height=h>0?h:s->height;
}
static void top_close(void*data,struct xdg_toplevel*top){(void)top;signal_close(data);}
static const struct xdg_toplevel_listener top_l={.configure=top_configure,.close=top_close};
static void surface_configure(void*data,struct xdg_surface*xdg,uint32_t serial){
    dwp_sink*s=data;
    xdg_surface_ack_configure(xdg,serial);
    int w=s->pending_width,h=s->pending_height;
    if(!valid_size(w,h)){signal_close(s);return;}
    bool changed=!s->configured||w!=s->width||h!=s->height;
    s->width=w;s->height=h;s->configured=true;
    if(changed){
        cancel_touch(s);
        s->epoch++;
        if(s->cb.geometry)s->cb.geometry(s->ctx,s->generation,s->epoch,w,h);
    }
}
static const struct xdg_surface_listener xdg_l={.configure=surface_configure};
static void release_buffer(void*data,struct wl_buffer*buffer){
    (void)buffer;struct dwp_slot*slot=data;
    if(slot->busy){
        slot->busy=false;
        if(slot->s->cb.retired)slot->s->cb.retired(slot->s->ctx,slot->id);
    }
}
static const struct wl_buffer_listener release_l={.release=release_buffer};
static void frame_done(void*data,struct wl_callback*cb,uint32_t stamp){
    dwp_sink*s=data;
    wl_callback_destroy(cb);s->frame=NULL;s->frame_allowed=true;
    if(s->cb.ready)s->cb.ready(s->ctx,s->frame_id,stamp);
}
static const struct wl_callback_listener frame_l={.done=frame_done};

int dwp_dispatch(dwp_sink*s,int timeout_ms){
    if(!s||timeout_ms<0){errno=EINVAL;return -1;}
    if(s->closed)return 1;
    while(wl_display_prepare_read(s->display)!=0){
        if(wl_display_dispatch_pending(s->display)<0)return -1;
        if(s->closed)return 1;
    }
    int flush=wl_display_flush(s->display);
    if(flush<0&&errno!=EAGAIN){wl_display_cancel_read(s->display);return -1;}
    struct pollfd fd={.fd=wl_display_get_fd(s->display),.events=(short)(POLLIN|(flush<0?POLLOUT:0))};
    int n=poll(&fd,1,timeout_ms);
    if(n<=0){wl_display_cancel_read(s->display);return n<0&&errno!=EINTR?-1:0;}
    if(fd.revents&(POLLERR|POLLHUP|POLLNVAL)){wl_display_cancel_read(s->display);errno=ECONNRESET;return -1;}
    if(fd.revents&POLLIN){
        if(wl_display_read_events(s->display)<0)return -1;
        if(wl_display_dispatch_pending(s->display)<0)return -1;
    }else wl_display_cancel_read(s->display);
    if(fd.revents&POLLOUT){if(wl_display_flush(s->display)<0&&errno!=EAGAIN)return -1;}
    return s->closed?1:0;
}
static bool wait_flag(dwp_sink*s,bool*flag){
    int64_t deadline=nowms()+5000;
    while(!*flag&&!s->closed){
        int64_t left=deadline-nowms();
        if(left<=0){errno=ETIMEDOUT;return false;}
        if(dwp_dispatch(s,(int)(left>250?250:left))!=0)return false;
    }
    return *flag&&!s->closed;
}
static dwp_sink *setup(struct wl_display*display,uint64_t generation,int width,int height,dwp_callbacks cb,void*ctx){
    if(!display)return NULL;
    if(!generation||!valid_size(width,height)){wl_display_disconnect(display);errno=EINVAL;return NULL;}
    dwp_sink*s=calloc(1,sizeof(*s));
    if(!s){wl_display_disconnect(display);return NULL;}
    s->display=display;s->generation=generation;s->width=s->pending_width=width;s->height=s->pending_height=height;
    s->cb=cb;s->ctx=ctx;s->frame_allowed=true;
    for(int i=0;i<SLOT_COUNT;i++)s->slots[i].s=s;
    s->registry=wl_display_get_registry(display);if(!s->registry)goto fail;
    wl_registry_add_listener(s->registry,&reg_l,s);
    s->sync=wl_display_sync(display);if(!s->sync)goto fail;
    wl_callback_add_listener(s->sync,&sync_l,s);
    if(!wait_flag(s,&s->globals_ready)||!s->compositor||!s->shm||!s->wm)goto fail;
    // Format events can arrive after the registry round-trip; wait for another real sync.
    s->globals_ready=false;s->sync=wl_display_sync(display);if(!s->sync)goto fail;
    wl_callback_add_listener(s->sync,&sync_l,s);
    if(!wait_flag(s,&s->globals_ready)||!s->has_xrgb)goto fail;
    s->surface=wl_compositor_create_surface(s->compositor);if(!s->surface)goto fail;
    s->xdg=xdg_wm_base_get_xdg_surface(s->wm,s->surface);if(!s->xdg)goto fail;
    xdg_surface_add_listener(s->xdg,&xdg_l,s);
    s->top=xdg_surface_get_toplevel(s->xdg);if(!s->top)goto fail;
    xdg_toplevel_add_listener(s->top,&top_l,s);
    xdg_toplevel_set_title(s->top,"DenialDroid host presentation");
    xdg_toplevel_set_app_id(s->top,"org.denialdroid.presentation");
    wl_surface_commit(s->surface);
    if(!wait_flag(s,&s->configured))goto fail;
    return s;
fail:{int e=errno?errno:EPROTO;dwp_close(s);errno=e;return NULL;}
}
dwp_sink*dwp_open(const char*name,uint64_t generation,int w,int h,dwp_callbacks cb,void*ctx){
    return setup(wl_display_connect(name),generation,w,h,cb,ctx);
}
dwp_sink*dwp_open_fd(int fd,uint64_t generation,int w,int h,dwp_callbacks cb,void*ctx){
    return setup(wl_display_connect_to_fd(fd),generation,w,h,cb,ctx);
}
static void free_slot(struct dwp_slot*slot){
    if(slot->buffer)wl_buffer_destroy(slot->buffer);
    if(slot->map)munmap(slot->map,slot->bytes);
    slot->buffer=NULL;slot->map=NULL;slot->bytes=0;slot->busy=false;slot->width=0;slot->height=0;
}
static int new_fd(void){
#ifdef SYS_memfd_create
    int fd=(int)syscall(SYS_memfd_create,"denial-present",1u);
    if(fd>=0)return fd;
#endif
    const char*runtime=getenv("XDG_RUNTIME_DIR");
    if(!runtime){errno=ENOTSUP;return -1;}
    char *path=NULL;
    if(asprintf(&path,"%s/denial-present-XXXXXX",runtime)<0)return -1;
    int f=mkstemp(path);if(f>=0){unlink(path);fcntl(f,F_SETFD,FD_CLOEXEC);}
    free(path);return f;
}
static int allocate_slot(struct dwp_slot*slot,int w,int h){
    if(slot->buffer&&slot->width==w&&slot->height==h)return 0;
    free_slot(slot);
    size_t bytes=(size_t)w*h*4;
    if(!bytes||bytes>MAX_SLOT_BYTES){errno=EINVAL;return -1;}
    int fd=new_fd();if(fd<0)return -1;
    if(ftruncate(fd,(off_t)bytes)<0){int e=errno;close(fd);errno=e;return -1;}
    uint8_t*map=mmap(NULL,bytes,PROT_READ|PROT_WRITE,MAP_SHARED,fd,0);
    if(map==MAP_FAILED){int e=errno;close(fd);errno=e;return -1;}
    struct wl_shm_pool*pool=wl_shm_create_pool(slot->s->shm,fd,(int32_t)bytes);
    close(fd);
    if(!pool){munmap(map,bytes);errno=ENOMEM;return -1;}
    struct wl_buffer*b=wl_shm_pool_create_buffer(pool,0,w,h,w*4,WL_SHM_FORMAT_XRGB8888);
    wl_shm_pool_destroy(pool);
    if(!b){munmap(map,bytes);errno=ENOMEM;return -1;}
    wl_buffer_add_listener(b,&release_l,slot);
    slot->buffer=b;slot->map=map;slot->bytes=bytes;slot->width=w;slot->height=h;
    return 0;
}
int dwp_submit(dwp_sink*s,dwp_frame_id id,const uint8_t*rgba,int w,int h,size_t stride){
    if(!s||!rgba||!valid_size(w,h)||stride<(size_t)w*4||stride>SIZE_MAX/(size_t)h){errno=EINVAL;return -1;}
    if(s->closed){errno=EPIPE;return -1;}
    if(!s->configured||id.surface_generation!=s->generation||id.topology_epoch!=s->epoch||w!=s->width||h!=s->height||!id.serial||id.serial<=s->last_serial){
        errno=ESTALE;return -1;
    }
    if(!s->frame_allowed){errno=EAGAIN;return -1;}
    struct dwp_slot*slot=NULL;
    for(int i=0;i<SLOT_COUNT;i++)if(!s->slots[i].busy){slot=&s->slots[i];break;}
    if(!slot){errno=EAGAIN;return -1;}
    if(allocate_slot(slot,w,h)!=0)return -1;
    for(int y=0;y<h;y++){
        const uint8_t*src=rgba+(size_t)y*stride;uint8_t*dst=slot->map+(size_t)y*w*4;
        for(int x=0;x<w;x++,src+=4,dst+=4){
            // The API accepts the fully composited opaque output. If alpha
            // is provided it is premultiplied over black, XRGB ignores it.
            dst[0]=src[2];dst[1]=src[1];dst[2]=src[0];dst[3]=0xff;
        }
    }
    s->frame=wl_surface_frame(s->surface);if(!s->frame)return -1;
    wl_callback_add_listener(s->frame,&frame_l,s);
    s->frame_id=id;s->frame_allowed=false;slot->id=id;slot->busy=true;s->last_serial=id.serial;
    wl_surface_attach(s->surface,slot->buffer,0,0);
    if(wl_proxy_get_version((struct wl_proxy*)s->surface)>=4)wl_surface_damage_buffer(s->surface,0,0,w,h);
    else wl_surface_damage(s->surface,0,0,w,h);
    wl_surface_commit(s->surface);
    if(wl_display_flush(s->display)<0&&errno!=EAGAIN){signal_close(s);return -1;}
    return 0;
}
uint64_t dwp_epoch(const dwp_sink*s){return s?s->epoch:0;}
void dwp_close(dwp_sink*s){
    if(!s)return;
    if(s->frame)wl_callback_destroy(s->frame);
    if(s->sync)wl_callback_destroy(s->sync);
    for(int i=0;i<SLOT_COUNT;i++)free_slot(&s->slots[i]);
    release_seat(s,false);
    if(s->top)xdg_toplevel_destroy(s->top);
    if(s->xdg)xdg_surface_destroy(s->xdg);
    if(s->surface)wl_surface_destroy(s->surface);
    if(s->wm)xdg_wm_base_destroy(s->wm);
    if(s->shm)wl_shm_destroy(s->shm);
    if(s->compositor)wl_compositor_destroy(s->compositor);
    if(s->registry)wl_registry_destroy(s->registry);
    if(s->display){wl_display_flush(s->display);wl_display_disconnect(s->display);}
    free(s);
}
