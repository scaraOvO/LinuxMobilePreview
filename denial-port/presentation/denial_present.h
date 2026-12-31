/* GPL-3.0-only DenialDroid nested host output transport.
 * This is a Wayland CLIENT, not a compositor nor a Denial UI. */
#ifndef DENIAL_PRESENT_H
#define DENIAL_PRESENT_H
#include <stdint.h>
#include <stddef.h>
#ifdef __cplusplus
extern "C" {
#endif
typedef struct dwp_sink dwp_sink;
typedef struct {
    uint64_t surface_generation;
    uint64_t topology_epoch;
    uint64_t serial;
} dwp_frame_id;
typedef struct {
    void (*geometry)(void *ctx, uint64_t generation, uint64_t epoch, int width, int height);
    /* Actual wl_surface.frame callback; NOT precise physical presentation. */
    void (*ready)(void *ctx, dwp_frame_id id, uint32_t host_callback_ms);
    /* Actual wl_buffer.release; safe to retire the upstream buffer. */
    void (*retired)(void *ctx, dwp_frame_id id);
    void (*closed)(void *ctx);
} dwp_callbacks;
/* Run all methods and callbacks on one owner event-loop thread. A rendering
 * thread must queue completed frames to that owner. No callback may destroy
 * the sink reentrantly. Width/height are fallback for zero-size configure. */
dwp_sink *dwp_open(const char *display_name,uint64_t surface_generation,int width,int height,dwp_callbacks cb,void *ctx);
/* Takes ownership of a connected Unix socket fd. Test/embedding transport. */
dwp_sink *dwp_open_fd(int fd,uint64_t surface_generation,int width,int height,dwp_callbacks cb,void *ctx);
/* Dispatch actual Wayland messages up to timeout. 0 active, 1 closed, -1 error. */
int dwp_dispatch(dwp_sink *sink,int timeout_ms);
/* Opt-in wl_seat touch transport. Existing dwp_callbacks/dwp_open ABI is
 * unchanged: old output-only clients do not bind a seat. Coordinates are
 * surface-local pixels, never synthesized or normalized here. The slot is
 * bounded/stable for one contact; host_id is the actual Wayland contact ID.
 * Wayland timestamps are opaque wrapping milliseconds (not engine time). */
enum dwp_touch_kind { DWP_TOUCH_DOWN=0, DWP_TOUCH_UP=1, DWP_TOUCH_MOTION=2, DWP_TOUCH_CANCEL=3 };
typedef struct {
    uint64_t surface_generation,topology_epoch;
    uint32_t kind;
    int32_t slot,host_id;
    uint32_t time_ms;
    double x,y;
} dwp_touch_event;
typedef void (*dwp_touch_cb)(void *ctx,dwp_touch_event event);
/* Owner thread only, exactly once per sink. Seat discovery is asynchronous. */
int dwp_enable_touch(dwp_sink *sink,dwp_touch_cb cb,void *ctx);
/* Submit already-composited RGBA8 (opaque output). Copies pixels before
 * returning. 0 queued, -1 with errno EINVAL, ESTALE, EAGAIN, etc.
 * No pixels from a synthetic UI are generated here. */
int dwp_submit(dwp_sink *sink,dwp_frame_id id,const uint8_t *rgba,int width,int height,size_t stride);
void dwp_close(dwp_sink *sink);
uint64_t dwp_epoch(const dwp_sink *sink);
#ifdef __cplusplus
}
#endif
#endif
