/* Android EGL/GLES2 presentation. Real SHM pixels only; no synthetic desktop. GPL-3.0-only. */
#ifndef DD_EGL_PRESENT_H
#define DD_EGL_PRESENT_H
#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/native_window.h>
#include <stdbool.h>
#include <stdint.h>
struct dd_egl {
    EGLDisplay display;
    EGLSurface surface;
    EGLContext context;
    GLuint program, texture;
    GLint position, uv, sampler;
    int texture_w, texture_h;
    char renderer[160];
};
void dd_egl_close(struct dd_egl *g);
bool dd_egl_open(struct dd_egl *g, ANativeWindow *window, char *reason, size_t reason_size);
bool dd_egl_paint(struct dd_egl *g,const uint8_t *pixels,int w,int h,int *ox,int *oy,int *dw,int *dh);
#endif
