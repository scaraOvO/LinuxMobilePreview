#include "wsi_probe_colors.h"
#include <assert.h>
#include <string.h>
#include <stdio.h>
int main(void){
    const unsigned char orange[4]={255,64,0,255},blue[4]={0,128,255,255},transparent[4]={0,0,0,0};
    unsigned char pixels[8*36];memset(pixels,0,sizeof(pixels));
    assert(dd_wsi_probe_color(transparent)==0);
    assert(dd_wsi_probe_advance(0,2)==0);
    for(int y=0;y<8;y++)for(int x=0;x<8;x++)memcpy(pixels+y*36+x*4,orange,4);
    assert(dd_wsi_probe_frame(pixels,8,8,36)==1);
    unsigned mask=dd_wsi_probe_advance(0,dd_wsi_probe_frame(pixels,8,8,36));assert(mask==1);
    for(int y=0;y<8;y++)for(int x=0;x<8;x++)memcpy(pixels+y*36+x*4,blue,4);
    assert(dd_wsi_probe_frame(pixels,8,8,36)==2);
    assert(dd_wsi_probe_advance(mask,dd_wsi_probe_frame(pixels,8,8,36))==3);
    memcpy(pixels+2*36+2*4,transparent,4);
    assert(dd_wsi_probe_frame(pixels,8,8,36)==0);
    assert(dd_wsi_probe_frame(pixels,8,8,8)==0);
    assert(dd_wsi_probe_frame(NULL,8,8,36)==0);
    puts("PASS: native two-color SHM verifier, order, stride, transparency, mismatch");
}
