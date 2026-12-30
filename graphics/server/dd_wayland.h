#ifndef DD_WAYLAND_H
#define DD_WAYLAND_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
typedef struct ddw_server ddw_server;
/* Pixels are tightly packed RGBA8, valid only during callback. Callback occurs
 * on the Wayland server thread; do not block it or retain the pointer. */
typedef void (*ddw_frame_cb)(void *ctx, int width, int height, int stride, const uint8_t *rgba);
ddw_server *ddw_create(const char *absolute_socket_path, ddw_frame_cb cb, void *ctx);
int ddw_run(ddw_server *server);
void ddw_stop(ddw_server *server);
/* Caller must join run thread before destroying. */
void ddw_destroy(ddw_server *server);
/* Asynchronous thread-safe commands. 0 means queued; -1 + errno means refused.
 * Coordinates are logical output pixels; actions 0 down,1 up,2 move,3 cancel. */
int ddw_set_size(ddw_server *server, int w, int h);
int ddw_touch(ddw_server *server, int action, int id, float x, float y, uint32_t time_ms);
/* UTF-8 text-input-v3 commit, delivered only to the enabled focused client.
 * Returns 0 if queued; ENOTSUP if text-input build feature absent. */
int ddw_text(ddw_server *server, const char *utf8);
#ifdef __cplusplus
}
#endif
#endif
