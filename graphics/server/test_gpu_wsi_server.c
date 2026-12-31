#define _GNU_SOURCE
#include "dd_wayland.h"
#include "wsi_probe_colors.h"
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <sys/socket.h>
#include <sys/wait.h>
#include <stdatomic.h>
#include <assert.h>
extern ddw_server *ddw_test_create(int client_fd,ddw_frame_cb cb,void*ctx);
static atomic_uint mask;
static void frame(void*ctx,int w,int h,int stride,const uint8_t*p){(void)ctx;unsigned m=atomic_load(&mask);atomic_store(&mask,dd_wsi_probe_advance(m,dd_wsi_probe_frame(p,w,h,stride)));}
static void *run(void *s){ddw_run(s);return NULL;}
int main(int argc,char**argv){
    assert(argc==2);int fd[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    ddw_server*s=ddw_test_create(fd[0],frame,NULL);assert(s);assert(!ddw_set_size(s,320,240));
    char fdstr[20];snprintf(fdstr,sizeof fdstr,"%d",fd[1]);setenv("WAYLAND_SOCKET",fdstr,1);
    pid_t pid=fork();assert(pid>=0);if(!pid){close(fd[0]);execl(argv[1],argv[1],NULL);_exit(127);}
    close(fd[1]);pthread_t t;assert(!pthread_create(&t,NULL,run,s));
    int status;assert(waitpid(pid,&status,0)==pid);unsigned m=atomic_load(&mask);
    ddw_stop(s);pthread_join(t,NULL);ddw_destroy(s);
    printf("Host real Wayland SHM color sequence mask=%u child_status=%d\n",m,status);
    return !(WIFEXITED(status)&&WEXITSTATUS(status)==0&&m==3);
}
