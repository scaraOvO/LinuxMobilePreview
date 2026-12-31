#ifndef DD_FAST_PIXELS_H
#define DD_FAST_PIXELS_H
#include <stddef.h>
#include <stdint.h>
#include <stdbool.h>
#include <string.h>
#if defined(__aarch64__)
#include <arm_neon.h>
#endif
/* Wayland ARGB/XRGB8888 word -> bytewise RGBA. ARM64 Android is LE. */
static inline void dd_bgra_to_rgba(uint8_t *dst,const uint8_t *src,size_t pixels,bool opaque){
    size_t x=0;
#if defined(__aarch64__)
    for(;x+16<=pixels;x+=16){
        uint8x16x4_t v=vld4q_u8(src+x*4);
        uint8x16_t t=v.val[0];v.val[0]=v.val[2];v.val[2]=t;
        if(opaque)v.val[3]=vdupq_n_u8(255);
        vst4q_u8(dst+x*4,v);
    }
#endif
    for(;x<pixels;x++){uint32_t v;memcpy(&v,src+x*4,4);dst[x*4]=v>>16;dst[x*4+1]=v>>8;dst[x*4+2]=v;dst[x*4+3]=opaque?255:v>>24;}
}
/* Composite premultiplied RGBA over black exactly as the old scalar loop. */
static inline void dd_opaque_rgba(uint8_t *dst,const uint8_t *src,size_t pixels){
    size_t x=0;
#if defined(__aarch64__)
    for(;x+16<=pixels;x+=16){uint8x16x4_t v=vld4q_u8(src+x*4);v.val[3]=vdupq_n_u8(255);vst4q_u8(dst+x*4,v);}
#endif
    for(;x<pixels;x++){memcpy(dst+x*4,src+x*4,3);dst[x*4+3]=255;}
}
static inline void dd_black_rgba(uint8_t *dst,size_t pixels){
    size_t x=0;
#if defined(__aarch64__)
    uint8x16x4_t v={{vdupq_n_u8(0),vdupq_n_u8(0),vdupq_n_u8(0),vdupq_n_u8(255)}};
    for(;x+16<=pixels;x+=16)vst4q_u8(dst+x*4,v);
#endif
    for(;x<pixels;x++){dst[x*4]=0;dst[x*4+1]=0;dst[x*4+2]=0;dst[x*4+3]=255;}
}
#endif
