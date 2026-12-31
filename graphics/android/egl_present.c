#include "egl_present.h"
#include <stdio.h>
#include <string.h>
#include <strings.h>
#include <ctype.h>

static GLuint shader(GLenum type,const char *src){
    GLuint sh=glCreateShader(type);
    if(!sh)return 0;
    glShaderSource(sh,1,&src,NULL);glCompileShader(sh);
    GLint ok=0;glGetShaderiv(sh,GL_COMPILE_STATUS,&ok);
    if(!ok){glDeleteShader(sh);return 0;}
    return sh;
}
void dd_egl_close(struct dd_egl *g){
    if(g->display!=EGL_NO_DISPLAY){
        if(g->context!=EGL_NO_CONTEXT&&eglGetCurrentContext()==g->context){
            if(g->texture)glDeleteTextures(1,&g->texture);
            if(g->program)glDeleteProgram(g->program);
            eglMakeCurrent(g->display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        }
        if(g->surface!=EGL_NO_SURFACE)eglDestroySurface(g->display,g->surface);
        if(g->context!=EGL_NO_CONTEXT)eglDestroyContext(g->display,g->context);
        eglTerminate(g->display);
    }
    memset(g,0,sizeof(*g));
}
static bool contains(const char *s,const char *needle){
    size_t n=strlen(needle);
    for(;*s;s++)if(strncasecmp(s,needle,n)==0)return true;
    return false;
}
bool dd_egl_open(struct dd_egl *g,ANativeWindow *window,char *reason,size_t reason_size){
    memset(g,0,sizeof(*g));
    const char *stage="display";
    g->display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if(g->display==EGL_NO_DISPLAY||!eglInitialize(g->display,NULL,NULL))goto fail;
    stage="API"; if(!eglBindAPI(EGL_OPENGL_ES_API))goto fail;
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLConfig cfg;EGLint count=0,format=0;
    stage="config";if(!eglChooseConfig(g->display,attrs,&cfg,1,&count)||count!=1||
       !eglGetConfigAttrib(g->display,cfg,EGL_NATIVE_VISUAL_ID,&format))goto fail;
    stage="geometry";if(ANativeWindow_setBuffersGeometry(window,0,0,format)!=0)goto fail;
    EGLint ctx_attrs[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE};
    stage="context";g->context=eglCreateContext(g->display,cfg,EGL_NO_CONTEXT,ctx_attrs);
    if(g->context==EGL_NO_CONTEXT)goto fail;
    stage="surface";g->surface=eglCreateWindowSurface(g->display,cfg,window,NULL);
    if(g->surface==EGL_NO_SURFACE)goto fail;
    stage="current";if(!eglMakeCurrent(g->display,g->surface,g->surface,g->context))goto fail;
    const char *renderer=(const char*)glGetString(GL_RENDERER);
    if(!renderer){stage="renderer";goto fail;}
    snprintf(g->renderer,sizeof(g->renderer),"%s",renderer);
    // Do not pretend a software GLES driver is hardware.
    if(contains(renderer,"llvmpipe")||contains(renderer,"softpipe")||contains(renderer,"swiftshader")||
       contains(renderer,"software")||contains(renderer,"swrast")){
        snprintf(reason,reason_size,"software GLES: %.100s",renderer);dd_egl_close(g);return false;
    }
    stage="shader";
    GLuint vs=shader(GL_VERTEX_SHADER,"attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){gl_Position=vec4(p,0.,1.);v=t;}");
    GLuint fs=shader(GL_FRAGMENT_SHADER,"precision mediump float; varying vec2 v; uniform sampler2D image; void main(){gl_FragColor=texture2D(image,v);}");
    if(!vs||!fs){if(vs)glDeleteShader(vs);if(fs)glDeleteShader(fs);goto fail;}
    g->program=glCreateProgram();glAttachShader(g->program,vs);glAttachShader(g->program,fs);
    glLinkProgram(g->program);glDeleteShader(vs);glDeleteShader(fs);
    GLint linked=0;glGetProgramiv(g->program,GL_LINK_STATUS,&linked);
    if(!linked)goto fail;
    g->position=glGetAttribLocation(g->program,"p");g->uv=glGetAttribLocation(g->program,"t");
    g->sampler=glGetUniformLocation(g->program,"image");
    if(g->position<0||g->uv<0||g->sampler<0)goto fail;
    glGenTextures(1,&g->texture);glBindTexture(GL_TEXTURE_2D,g->texture);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    glPixelStorei(GL_UNPACK_ALIGNMENT,4);
    stage="texture";if(!g->texture||glGetError()!=GL_NO_ERROR)goto fail;
    return true;
fail:
    snprintf(reason,reason_size,"EGL/GLES %s failed (0x%x)",stage,eglGetError());
    dd_egl_close(g);return false;
}
bool dd_egl_paint(struct dd_egl *g,const uint8_t *pixels,int w,int h,int *ox,int *oy,int *dw,int *dh){
    EGLint width=0,height=0;
    if(!eglQuerySurface(g->display,g->surface,EGL_WIDTH,&width)||
       !eglQuerySurface(g->display,g->surface,EGL_HEIGHT,&height)||width<1||height<1)return false;
    *dw=width;*dh=height;
    if((int64_t)*dw*h>(int64_t)*dh*w)*dw=(int)((int64_t)*dh*w/h);
    else *dh=(int)((int64_t)*dw*h/w);
    if(*dw<1)*dw=1;if(*dh<1)*dh=1;
    *ox=(width-*dw)/2;*oy=(height-*dh)/2;
    glViewport(0,0,width,height);glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT);
    glViewport(*ox,height-*oy-*dh,*dw,*dh);
    glUseProgram(g->program);glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,g->texture);
    if(g->texture_w!=w||g->texture_h!=h){
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        g->texture_w=w;g->texture_h=h;
    }else glTexSubImage2D(GL_TEXTURE_2D,0,0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
    // SHM row 0 is top. Flip texture coordinates, not guest pixels.
    const GLfloat xy[]={-1,-1, 1,-1, -1,1, 1,1};
    const GLfloat uv[]={0,1, 1,1, 0,0, 1,0};
    glUniform1i(g->sampler,0);glEnableVertexAttribArray((GLuint)g->position);
    glEnableVertexAttribArray((GLuint)g->uv);
    glVertexAttribPointer((GLuint)g->position,2,GL_FLOAT,GL_FALSE,0,xy);
    glVertexAttribPointer((GLuint)g->uv,2,GL_FLOAT,GL_FALSE,0,uv);
    glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    if(glGetError()!=GL_NO_ERROR)return false;
    return eglSwapBuffers(g->display,g->surface)==EGL_TRUE;
}
