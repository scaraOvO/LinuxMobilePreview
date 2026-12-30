#define _GNU_SOURCE
#include <assert.h>
#include <poll.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/mman.h>
#include <unistd.h>
#include <wayland-client.h>
#include <wayland-server-core.h>
#include <wayland-util.h>
#include "xdg-shell-client-protocol.h"
static struct wl_shm *shm;
static int ready,format_seen;
static void fmt(void *data,struct wl_shm *s,uint32_t format){(void)data;(void)s;if(format==WL_SHM_FORMAT_ARGB8888)format_seen=1;}
static const struct wl_shm_listener shm_l={fmt};
static void global(void *data,struct wl_registry *r,uint32_t name,const char *interface,uint32_t version){
 (void)data;(void)version;
 if(!strcmp(interface,"wl_shm")){
   shm=wl_registry_bind(r,name,&wl_shm_interface,1);
   wl_shm_add_listener(shm,&shm_l,NULL);
 }
}
static void remove_global(void *data,struct wl_registry *r,uint32_t name){(void)data;(void)r;(void)name;}
static const struct wl_registry_listener reg_l={global,remove_global};
static void done(void *d,struct wl_callback *c,uint32_t serial){(void)d;(void)serial;ready++;wl_callback_destroy(c);}
static const struct wl_callback_listener cb_l={done};
static void dispatch(struct wl_display *server,struct wl_display *client,int count){
 for(int i=0;i<count;i++){
  assert(wl_display_flush(client)>=0);
  assert(wl_event_loop_dispatch(wl_display_get_event_loop(server),0)>=0);
  wl_display_flush_clients(server);
  struct pollfd p={wl_display_get_fd(client),POLLIN,0};
  if(poll(&p,1,10)>0)assert(wl_display_dispatch(client)>=0);
 }
}
int main(void){
 int fd[2];assert(socketpair(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0,fd)==0);
 struct wl_display *server=wl_display_create();assert(server);
 assert(wl_display_init_shm(server)==0);
 struct wl_client *server_client=wl_client_create(server,fd[0]);assert(server_client);
 struct wl_display *client=wl_display_connect_to_fd(fd[1]);assert(client);
 struct wl_registry *r=wl_display_get_registry(client);assert(r);
 assert(wl_registry_add_listener(r,&reg_l,NULL)==0);
 wl_callback_add_listener(wl_display_sync(client),&cb_l,NULL);
 dispatch(server,client,20);assert(ready==1&&shm&&format_seen);
 int buf_fd=memfd_create("wayland-smoke",MFD_CLOEXEC);assert(buf_fd>=0);
 assert(ftruncate(buf_fd,16)==0);
 struct wl_shm_pool *pool=wl_shm_create_pool(shm,buf_fd,16);assert(pool);
 struct wl_buffer *buffer=wl_shm_pool_create_buffer(pool,0,2,2,8,WL_SHM_FORMAT_ARGB8888);assert(buffer);
 close(buf_fd);
 wl_callback_add_listener(wl_display_sync(client),&cb_l,NULL);
 dispatch(server,client,20);assert(ready==2&&wl_display_get_error(client)==0);
 assert(xdg_wm_base_interface.version>=1);
 wl_buffer_destroy(buffer);wl_shm_pool_destroy(pool);wl_shm_destroy(shm);wl_registry_destroy(r);
 dispatch(server,client,2);
 wl_display_disconnect(client);wl_display_destroy_clients(server);wl_display_destroy(server);
 puts("PASS: native host Wayland client/server registry, sync, wl_shm formats, FD transfer and buffer creation");
 return 0;
}
