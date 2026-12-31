#!/usr/bin/env python3
"""Compile exact patched WSI memory selector in a small host harness."""
from pathlib import Path
import subprocess, sys, tempfile
p=Path(sys.argv[1])/"src/vulkan/wsi/wsi_common.c"
source=p.read_text()
part=source[source.index("static uint32_t\nwsi_select_uncached_host_type"):source.index("static uint32_t\nwsi_select_host_memory_type")]
harness=r'''
#include <stdint.h>
#include <assert.h>
#include <stdio.h>
typedef uint32_t VkMemoryPropertyFlags;
enum { VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT=1, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT=2, VK_MEMORY_PROPERTY_HOST_COHERENT_BIT=4,VK_MEMORY_PROPERTY_HOST_CACHED_BIT=8 };
typedef struct {VkMemoryPropertyFlags propertyFlags;} VkMemoryType;
typedef struct {uint32_t memoryTypeCount; VkMemoryType memoryTypes[32];} VkPhysicalDeviceMemoryProperties;
'''+part+r'''
int main(void){
  VkPhysicalDeviceMemoryProperties p={.memoryTypeCount=4,.memoryTypes={{15},{7},{3},{1}}};
  assert(wsi_select_uncached_host_type(&p,15)==1);
  assert(wsi_select_uncached_host_type(&p,1)==UINT32_MAX);
  assert(wsi_select_uncached_host_type(&p,4)==UINT32_MAX);
  assert(wsi_select_uncached_host_type(&p,2)==1);
  assert(wsi_select_uncached_host_type(&p,0)==UINT32_MAX);
  puts("PASS: actual WSI uncached coherent memory selector, type mask, cached rejection, fallback");
}
'''
with tempfile.TemporaryDirectory() as d:
 c=Path(d)/"test.c"; exe=Path(d)/"test";c.write_text(harness)
 subprocess.run(["cc","-std=c11","-Wall","-Wextra","-Werror",str(c),"-o",str(exe)],check=True)
 subprocess.run([str(exe)],check=True)
