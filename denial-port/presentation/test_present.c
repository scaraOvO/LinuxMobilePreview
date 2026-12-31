#define _GNU_SOURCE
#include "denial_present.h"
#include "dd_wayland.h"
#include <assert.h>
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>

extern ddw_server *ddw_test_create(int fd,ddw_frame_cb cb,void*ctx);
struct capture {
    pthread_mutex_t mu;
    int n,w,h;
    uint8_t first[4],last[4];
};
static void pixels(void*ctx,int w,int h,int stride,const uint8_t*p){
    struct capture*c=ctx;
    pthread_mutex_lock(&c->mu);
    c->n++;c->w=w;c->h=h;
    memcpy(c->first,p,4);memcpy(c->last,p+(size_t)(h-1)*stride+(size_t)(w-1)*4,4);
    pthread_mutex_unlock(&c->mu);
}
struct callbacks {
    uint64_t generation,epoch;
    int w,h,changes,ready,retired,closed;
    dwp_frame_id ready_id,retired_id;
    dwp_touch_event touch[32];
    int touches;
};
static void touched(void*ctx,dwp_touch_event e){
    struct callbacks*c=ctx;
    assert(c->touches<32);
    c->touch[c->touches++]=e;
}
static void geometry(void*ctx,uint64_t g,uint64_t e,int w,int h){
    struct callbacks*c=ctx;c->generation=g;c->epoch=e;c->w=w;c->h=h;c->changes++;
}
static void ready(void*ctx,dwp_frame_id id,uint32_t stamp){
    (void)stamp;struct callbacks*c=ctx;c->ready++;c->ready_id=id;
}
static void retired(void*ctx,dwp_frame_id id){
    struct callbacks*c=ctx;c->retired++;c->retired_id=id;
}
static void closed(void*ctx){((struct callbacks*)ctx)->closed++;}
static void*run(void*ptr){assert(ddw_run(ptr)==0);return NULL;}
int main(void){
    int fds[2];assert(socketpair(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0,fds)==0);
    struct capture cap={.mu=PTHREAD_MUTEX_INITIALIZER};
    ddw_server*server=ddw_test_create(fds[0],pixels,&cap);assert(server);
    assert(ddw_set_size(server,32,24)==0);
    pthread_t th;assert(pthread_create(&th,NULL,run,server)==0);
    struct callbacks ack={0};
    dwp_callbacks callbacks={geometry,ready,retired,closed};
    dwp_sink*s=dwp_open_fd(fds[1],7,32,24,callbacks,&ack);assert(s);
    assert(ack.generation==7&&ack.epoch==1&&ack.w==32&&ack.h==24);
    assert(dwp_enable_touch(s,touched,&ack)==0);
    errno=0;assert(dwp_enable_touch(s,touched,&ack)<0&&errno==EINVAL);
    // Actual seat capability and get_touch requests are asynchronous; pump
    // the wire before sending contacts through the real server.
    for(int i=0;i<8;i++)assert(dwp_dispatch(s,20)==0);
    int w=ack.w,h=ack.h;
    uint8_t*frame=malloc((size_t)w*h*4);assert(frame);
    for(int n=0;n<w*h;n++){frame[4*n]=(uint8_t)(n==w*h-1?7:231);frame[4*n+1]=(uint8_t)(n==w*h-1?199:20);frame[4*n+2]=40;frame[4*n+3]=255;}
    dwp_frame_id id={7,1,1};
    assert(dwp_submit(s,id,frame,w,h,w*4)==0);
    errno=0;assert(dwp_submit(s,(dwp_frame_id){7,1,2},frame,w,h,w*4)<0&&errno==EAGAIN);
    for(int i=0;i<100&&(!ack.ready||!ack.retired);i++)assert(dwp_dispatch(s,50)==0);
    assert(ack.ready==1&&ack.retired==1&&ack.ready_id.serial==1&&ack.retired_id.serial==1);
    pthread_mutex_lock(&cap.mu);
    assert(cap.w==32&&cap.h==24&&cap.first[0]==231&&cap.first[1]==20&&cap.first[2]==40&&cap.last[0]==7&&cap.last[1]==199&&cap.last[2]==40);
    pthread_mutex_unlock(&cap.mu);
    printf("PASS genuine xdg Wayland sink: RGBA→XRGB SHM FD transport, exact pixels, frame callback and release IDs\n");
    assert(ddw_touch(server,0,41,3.5f,5.25f,100)==0);
    assert(ddw_touch(server,0,99,12.f,20.f,101)==0);
    assert(ddw_touch(server,2,41,6.25f,8.5f,102)==0);
    assert(ddw_touch(server,1,99,0,0,103)==0);
    assert(ddw_touch(server,3,0,0,0,104)==0);
    for(int i=0;i<100&&ack.touches<5;i++)assert(dwp_dispatch(s,20)==0);
    assert(ack.touches==5);
    dwp_touch_event*a=ack.touch;
    assert(a[0].kind==DWP_TOUCH_DOWN&&a[0].host_id==41&&a[0].slot==0&&a[0].x==3.5&&a[0].y==5.25&&a[0].time_ms==100);
    assert(a[1].kind==DWP_TOUCH_DOWN&&a[1].host_id==99&&a[1].slot==1);
    assert(a[2].kind==DWP_TOUCH_MOTION&&a[2].slot==0&&a[2].x==6.25&&a[2].y==8.5&&a[2].time_ms==102);
    assert(a[3].kind==DWP_TOUCH_UP&&a[3].slot==1&&a[3].x==12.&&a[3].y==20.&&a[3].time_ms==103);
    assert(a[4].kind==DWP_TOUCH_CANCEL&&a[4].slot==0&&a[4].host_id==41);
    for(int i=0;i<5;i++)assert(a[i].surface_generation==7&&a[i].topology_epoch==1);
    printf("PASS real wl_seat/wl_touch: two contacts, fractional coordinates, motion, up and cancel\n");

    assert(ddw_touch(server,0,7,1.f,2.f,105)==0);
    for(int i=0;i<100&&ack.touches<6;i++)assert(dwp_dispatch(s,20)==0);
    assert(ack.touches==6&&ack.touch[5].kind==DWP_TOUCH_DOWN&&ack.touch[5].slot==0);
    assert(ddw_set_size(server,40,30)==0);
    for(int i=0;i<100&&ack.epoch<2;i++)assert(dwp_dispatch(s,50)==0);
    assert(ack.epoch==2&&ack.w==40&&ack.h==30&&dwp_epoch(s)==2);
    assert(ack.touches==7&&ack.touch[6].kind==DWP_TOUCH_CANCEL&&ack.touch[6].topology_epoch==1);
    // A contact from the retired geometry can no longer reach the shell.
    assert(ddw_touch(server,2,7,4.f,5.f,106)==0);
    assert(ddw_touch(server,1,7,0.f,0.f,107)==0);
    for(int i=0;i<5;i++)assert(dwp_dispatch(s,20)==0);
    assert(ack.touches==7);

    errno=0;assert(dwp_submit(s,(dwp_frame_id){7,1,2},frame,w,h,w*4)<0&&errno==ESTALE);
    free(frame);w=ack.w;h=ack.h;frame=calloc((size_t)w*h,4);assert(frame);
    for(int i=0;i<w*h;i++){frame[i*4]=3;frame[4*i+1]=4;frame[4*i+2]=200;frame[4*i+3]=255;}
    assert(dwp_submit(s,(dwp_frame_id){7,2,2},frame,w,h,w*4)==0);
    for(int i=0;i<100&&(ack.ready<2||ack.retired<2);i++)assert(dwp_dispatch(s,50)==0);
    assert(ack.ready==2&&ack.retired==2&&ack.ready_id.topology_epoch==2&&ack.retired_id.serial==2);
    pthread_mutex_lock(&cap.mu);
    assert(cap.w==40&&cap.h==30&&cap.first[0]==3&&cap.first[1]==4&&cap.first[2]==200);
    pthread_mutex_unlock(&cap.mu);
    printf("PASS real host resize/ack, stale epoch refused, second true buffer retirement\n");
    free(frame);dwp_close(s);ddw_stop(server);pthread_join(th,NULL);ddw_destroy(server);
    pthread_mutex_destroy(&cap.mu);return 0;
}
