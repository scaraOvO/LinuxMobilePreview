#include <wayland-server-core.h>
#include <wayland-client-core.h>
#include <wayland-server-protocol.h>
#include "xdg-shell-server-protocol.h"
int smoke(void){
  struct wl_display *display=wl_display_create();
  if(!display)return -1;
  int rc=wl_display_init_shm(display);
  wl_display_destroy(display);
  return rc + (xdg_wm_base_interface.version < 1);
}
