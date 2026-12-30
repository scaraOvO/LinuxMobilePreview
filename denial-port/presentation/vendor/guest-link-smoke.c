#include <wayland-client.h>
#include "xdg-shell-client-protocol.h"
#include <stdio.h>
int main(void) {
    struct wl_display *display = wl_display_connect(NULL);
    if (display) wl_display_disconnect(display);
    printf("Wayland xdg_wm_base version %d\n", xdg_wm_base_interface.version);
    return display ? 0 : 1;
}
