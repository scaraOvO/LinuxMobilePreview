/*
 * DenialDroid Android output bridge (GPL-3.0-only).
 * Receives genuine Wayland SHM frames from dd_wayland. Only the latest frame
 * is queued; ANativeWindow calls never block the Wayland event loop.
 */
#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include "dd_wayland.h"

struct bridge {
    pthread_mutex_t mutex;
    pthread_cond_t condition;
    pthread_t server_thread,render_thread;
    ddw_server *server;
    ANativeWindow *window;
    bool stopped,run_alive;
    int view_width,view_height;
    uint8_t *pending;
    int pending_width,pending_height;
    uint64_t frame_count;
    int frame_width,frame_height,draw_x,draw_y,draw_w,draw_h;
};
static void frame(void *opaque,int width,int height,int stride,const uint8_t *rgba){
    struct bridge *b=opaque;
    if(!rgba||width<=0||height<=0||width>4096||height>4096||stride<width*4)return;
    size_t row=(size_t)width*4,size=row*(size_t)height;
    uint8_t *next=malloc(size);
    if(!next)return;
    for(int y=0;y<height;y++)memcpy(next+(size_t)y*row,rgba+(size_t)y*stride,row);
    pthread_mutex_lock(&b->mutex);
    if(b->stopped){pthread_mutex_unlock(&b->mutex);free(next);return;}
    free(b->pending);
    b->pending=next;b->pending_width=width;b->pending_height=height;
    pthread_cond_signal(&b->condition);
    pthread_mutex_unlock(&b->mutex);
}
static void paint(struct bridge *b,ANativeWindow *w,const uint8_t *rgba,int width,int height){
    ANativeWindow_Buffer out={0};
    if(ANativeWindow_lock(w,&out,NULL)!=0)return;
    int dw=0,dh=0,ox=0,oy=0;
    bool valid=out.bits&&out.width>0&&out.height>0&&out.stride>=out.width&&out.format==WINDOW_FORMAT_RGBA_8888;
    if(valid){
        dw=out.width;dh=out.height;
        if((int64_t)dw*height>(int64_t)dh*width)dw=(int)((int64_t)dh*width/height);
        else dh=(int)((int64_t)dw*height/width);
        if(dw<1)dw=1;if(dh<1)dh=1;
        ox=(out.width-dw)/2;oy=(out.height-dh)/2;
        // Only render the real client-provided scene; black pixel margins preserve its aspect.
        for(int y=0;y<out.height;y++){
            uint32_t *dst=(uint32_t*)((uint8_t*)out.bits+(size_t)y*out.stride*4);
            if(y<oy||y>=oy+dh){for(int x=0;x<out.width;x++)dst[x]=0xff000000u;continue;}
            for(int x=0;x<ox;x++)dst[x]=0xff000000u;
            for(int x=ox+dw;x<out.width;x++)dst[x]=0xff000000u;
            const uint8_t *src=rgba+((size_t)((int64_t)(y-oy)*height/dh)*width*4);
            if(dw==width)memcpy(dst+ox,src,(size_t)dw*4);
            else for(int x=0;x<dw;x++)memcpy(dst+ox+x,src+(size_t)((int64_t)x*width/dw)*4,4);
        }
    }
    int posted=ANativeWindow_unlockAndPost(w);
    if(valid&&posted==0){
        pthread_mutex_lock(&b->mutex);
        if(b->window==w){b->frame_count++;b->frame_width=width;b->frame_height=height;
            b->draw_x=ox;b->draw_y=oy;b->draw_w=dw;b->draw_h=dh;}
        pthread_mutex_unlock(&b->mutex);
    }
}
static void *render_main(void *opaque){
    struct bridge *b=opaque;
    while(true){
        pthread_mutex_lock(&b->mutex);
        while(!b->stopped&&(!b->pending||!b->window))pthread_cond_wait(&b->condition,&b->mutex);
        if(b->stopped){pthread_mutex_unlock(&b->mutex);break;}
        uint8_t *pixels=b->pending;
        int w=b->pending_width,h=b->pending_height;
        b->pending=NULL;
        ANativeWindow *window=b->window;
        ANativeWindow_acquire(window);
        pthread_mutex_unlock(&b->mutex);
        paint(b,window,pixels,w,h);
        ANativeWindow_release(window);
        free(pixels);
    }
    return NULL;
}
static void *server_main(void *opaque){
    struct bridge *b=opaque;
    int rc=ddw_run(b->server);
    pthread_mutex_lock(&b->mutex);b->run_alive=false;pthread_mutex_unlock(&b->mutex);
    __android_log_print(rc?ANDROID_LOG_ERROR:ANDROID_LOG_INFO,"DenialDroid-Wayland","Wayland event loop exit: %d",rc);
    return NULL;
}
static void free_bridge(struct bridge *b){
    if(!b)return;
    if(b->window)ANativeWindow_release(b->window);
    free(b->pending);pthread_cond_destroy(&b->condition);pthread_mutex_destroy(&b->mutex);free(b);
}

JNIEXPORT jlong JNICALL Java_org_denialdroid_app_graphics_WaylandNative_start(JNIEnv *env,jobject self,jstring path){
    (void)self;
    const char *socket=(*env)->GetStringUTFChars(env,path,NULL);
    if(!socket)return 0;
    struct bridge *b=calloc(1,sizeof(*b));
    if(!b){(*env)->ReleaseStringUTFChars(env,path,socket);return 0;}
    if(pthread_mutex_init(&b->mutex,NULL)!=0){free(b);(*env)->ReleaseStringUTFChars(env,path,socket);return 0;}
    if(pthread_cond_init(&b->condition,NULL)!=0){pthread_mutex_destroy(&b->mutex);free(b);(*env)->ReleaseStringUTFChars(env,path,socket);return 0;}
    b->server=ddw_create(socket,frame,b);
    (*env)->ReleaseStringUTFChars(env,path,socket);
    if(!b->server){free_bridge(b);return 0;}
    if(pthread_create(&b->render_thread,NULL,render_main,b)!=0){ddw_destroy(b->server);free_bridge(b);return 0;}
    b->run_alive=true;
    if(pthread_create(&b->server_thread,NULL,server_main,b)!=0){
        pthread_mutex_lock(&b->mutex);b->stopped=true;pthread_cond_signal(&b->condition);pthread_mutex_unlock(&b->mutex);
        pthread_join(b->render_thread,NULL);ddw_destroy(b->server);free_bridge(b);return 0;
    }
    return (jlong)(intptr_t)b;
}
JNIEXPORT jboolean JNICALL Java_org_denialdroid_app_graphics_WaylandNative_setSurface(JNIEnv *env,jobject self,jlong handle,jobject surface,jint width,jint height){
    (void)self;
    struct bridge *b=(void*)(intptr_t)handle;
    if(!b)return JNI_FALSE;
    ANativeWindow *next=surface?ANativeWindow_fromSurface(env,surface):NULL;
    if(surface&&!next)return JNI_FALSE;
    if(next&&(width<=0||height<=0||ANativeWindow_setBuffersGeometry(next,width,height,WINDOW_FORMAT_RGBA_8888)!=0)){
        ANativeWindow_release(next);return JNI_FALSE;
    }
    pthread_mutex_lock(&b->mutex);ANativeWindow *old=b->window;
    b->window=next;b->view_width=width;b->view_height=height;b->draw_w=0;b->draw_h=0;
    pthread_cond_signal(&b->condition);pthread_mutex_unlock(&b->mutex);
    if(old)ANativeWindow_release(old);
    if(next&&ddw_set_size(b->server,width,height)!=0)return JNI_FALSE;
    return JNI_TRUE;
}
JNIEXPORT jboolean JNICALL Java_org_denialdroid_app_graphics_WaylandNative_touch(JNIEnv *env,jobject self,jlong handle,jint action,jint id,jfloat x,jfloat y,jlong time){
    (void)env;(void)self;
    struct bridge *b=(void*)(intptr_t)handle;if(!b)return JNI_FALSE;
    pthread_mutex_lock(&b->mutex);
    // Real guest output coordinates, accounting for any aspect-preserving margins.
    if(b->draw_w>0&&b->draw_h>0){
        x=(x-b->draw_x)*(float)b->frame_width/b->draw_w;
        y=(y-b->draw_y)*(float)b->frame_height/b->draw_h;
    }
    pthread_mutex_unlock(&b->mutex);
    return ddw_touch(b->server,action,id,x,y,(uint32_t)time)==0?JNI_TRUE:JNI_FALSE;
}
JNIEXPORT jlong JNICALL Java_org_denialdroid_app_graphics_WaylandNative_frames(JNIEnv *env,jobject self,jlong handle){
    (void)env;(void)self;struct bridge *b=(void*)(intptr_t)handle;if(!b)return 0;
    pthread_mutex_lock(&b->mutex);jlong value=(jlong)b->frame_count;pthread_mutex_unlock(&b->mutex);return value;
}
JNIEXPORT jboolean JNICALL Java_org_denialdroid_app_graphics_WaylandNative_running(JNIEnv *env,jobject self,jlong handle){
    (void)env;(void)self;struct bridge *b=(void*)(intptr_t)handle;if(!b)return JNI_FALSE;
    pthread_mutex_lock(&b->mutex);bool value=b->run_alive;pthread_mutex_unlock(&b->mutex);return value?JNI_TRUE:JNI_FALSE;
}
JNIEXPORT void JNICALL Java_org_denialdroid_app_graphics_WaylandNative_stop(JNIEnv *env,jobject self,jlong handle){
    (void)env;(void)self;struct bridge *b=(void*)(intptr_t)handle;if(!b)return;
    ddw_stop(b->server);
    pthread_join(b->server_thread,NULL);
    pthread_mutex_lock(&b->mutex);b->stopped=true;pthread_cond_signal(&b->condition);pthread_mutex_unlock(&b->mutex);
    pthread_join(b->render_thread,NULL);
    ddw_destroy(b->server);
    free_bridge(b);
}
#ifdef DDW_ENABLE_TEXT_INPUT
JNIEXPORT jboolean JNICALL Java_org_denialdroid_app_graphics_WaylandNative_text(JNIEnv *env,jobject self,jlong handle,jbyteArray utf8){
    (void)self;
    struct bridge *b=(void*)(intptr_t)handle;if(!b||!utf8)return JNI_FALSE;
    jsize size=(*env)->GetArrayLength(env,utf8);
    if(size<=0||size>4096)return JNI_FALSE;
    char buffer[4097];
    (*env)->GetByteArrayRegion(env,utf8,0,size,(jbyte*)buffer);
    if((*env)->ExceptionCheck(env)||memchr(buffer,0,(size_t)size))return JNI_FALSE;
    buffer[size]='\0';
    return ddw_text(b->server,buffer)==0?JNI_TRUE:JNI_FALSE;
}
#endif
