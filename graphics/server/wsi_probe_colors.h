/* Recognize only known probe colors from actual server-rendered RGBA bytes.
 * No synthetic frame is injected. */
#ifndef DD_WSI_PROBE_COLORS_H
#define DD_WSI_PROBE_COLORS_H
#include <stdint.h>
#include <stddef.h>
static inline unsigned dd_wsi_probe_color(const uint8_t *p){
    if(p[0]>=250 && p[1]>=59 && p[1]<=69 && p[2]<=5 && p[3]>=250)return 1;
    if(p[0]<=5 && p[1]>=123 && p[1]<=133 && p[2]>=250 && p[3]>=250)return 2;
    return 0;
}
static inline unsigned dd_wsi_probe_frame(const uint8_t *rgba,int w,int h,int stride){
    if(!rgba||w<4||h<4||stride<w*4)return 0;
    int x=w/4<160?w/4:160,y=h/4<160?h/4:160;
    const uint8_t *p=rgba+(size_t)y*stride+(size_t)x*4;
    const uint8_t *q=rgba+(size_t)(y/2)*stride+(size_t)(x/2)*4;
    unsigned a=dd_wsi_probe_color(p),b=dd_wsi_probe_color(q);
    return a==b?a:0;
}
static inline unsigned dd_wsi_probe_advance(unsigned mask,unsigned color){
    if(color==1)mask|=1;
    if(color==2&&(mask&1))mask|=2;
    return mask;
}
#endif
