#include "fast_pixels.h"
#include <assert.h>
#include <stdio.h>
int main(void){
    uint8_t src[37*4],dst[37*4],opaque[37*4];
    for(size_t i=0;i<37;i++){src[4*i]=(uint8_t)i;src[4*i+1]=42;src[4*i+2]=95;src[4*i+3]=(uint8_t)(i*3);}
    dd_bgra_to_rgba(dst,src,37,false);
    for(size_t i=0;i<37;i++){assert(dst[i*4]==95&&dst[i*4+1]==42&&dst[i*4+2]==i&&dst[i*4+3]==i*3);}
    dd_opaque_rgba(opaque,dst,37);
    for(size_t i=0;i<37;i++){assert(!memcmp(opaque+i*4,dst+i*4,3)&&opaque[i*4+3]==255);}
    dd_bgra_to_rgba(dst,src,37,true);for(size_t i=0;i<37;i++)assert(dst[i*4+3]==255);
    dd_black_rgba(dst,37);for(size_t i=0;i<37;i++)assert(dst[i*4]==0&&dst[i*4+1]==0&&dst[i*4+2]==0&&dst[i*4+3]==255);
    puts("PASS: exact color and alpha equivalence, including non-vector tail");
}
