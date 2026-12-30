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
};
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
    assert(ddw_set_size(server,40,30)==0);
    for(int i=0;i<100&&ack.epoch<2;i++)assert(dwp_dispatch(s,50)==0);
    assert(ack.epoch==2&&ack.w==40&&ack.h==30&&dwp_epoch(s)==2);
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
