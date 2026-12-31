# Guest input port validation

- Upstream Denial exactly 66938f648fd7c24134a5d5785a2374ff64d99d9f; all 12 Dev8
  patches applied with strict checks before new patch.
- Pinned official Settings GPUI source revision
  1529971023a4ab097614eeb07494b3fe390e7948 was inspected: its Linux Wayland
  backend explicitly binds a wl_touch resource on seat capability and dispatches
  Down/Motion/Up/Cancel to genuine GPUI TouchEvent. No mouse emulation is needed
  for that binary. Other guest clients need their own native touch support.
- Patch 0013 reuses the actual libinput routing policy: shell regions and
  keyboard/over-lock routing, desktop canonical hit test, native Wayland
  touch grab, guest surface projection, per-slot ownership and edge gesture
  claiming. Hosts apply physical atlas-pixel-to-logical mapping before that
  shared routing path; each transport contact is framed at Smithay. Host
  contacts entering an existing client session reuse its captured initial
  projection. Authentication boundary and shutdown use native device reset.
- Actual production geometry helper compiled as Rust unit tests: 3 passed.
  No emulated or fake window was used as an Android device test.
- Actual Rust 1.98.0 ARM64 GNU cross-build of all 13 patches passed,
  cargo --locked --offline, 2m54s on this host. Four upstream unused/dead-code
  warnings. Prepared actual stripped binary with 64 KiB ELF LOAD alignment,
  /lib/ld-linux-aarch64.so.1 interpreter and matching dwp_enable_touch ABI.
  SHA256 7ed1f8f25608a2a9709ba0fee39593d3ef894e152519ec397a2236c3e9025178.
- Device confirmation still required: launch Settings, tap a real clickable
  control; logs must show host touch Down dispatched through Smithay client
  route. Drag from the selected app, try two-finger contacts, then open
  control center and verify Flutter shell gestures remain available. Check
  lock transition does not retain app contacts. Actual compositor builds do
  not establish that a physical Android device received successful touch.
- Patch 0014 queries actual current Flutter raster EGL context using
  glGetString(GL_VENDOR, GL_RENDERER, GL_VERSION) at real FBO initialization.
  Full strict 14-patch chain and second locked/offline ARM64 GNU binary build
  passed. GPU claims still require device log of this exact context AND
  actual completed output.
  Combined asset SHA256: 970929b4a5e0923b32edce98bd34d7d7e1dca1e14ecdb2fe0b3e03a65a3ce066
