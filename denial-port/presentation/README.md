# Stage 3C — genuine guest presentation transport

The Denial host output path needs to send finished real RGBA frames to the Android
Wayland compositor. This directory is a real **Wayland client presentation sink**,
not a separate compositor, UI imitation, or a completed Denial port.

## Actual ABI and implementation

- denial_present.c / .h: xdg-shell toplevel configure/ack; two bounded real wl_shm
  buffers via memfd (private-file fallback), XRGB output conversion from opaque
  RGBA frames, frame callback, release, resize/epoch and stale-frame refusal.
  Callbacks occur on the event-loop owner. A real wl_surface.frame callback is
  a readiness signal, not physical scanout timing. wl_buffer.release signals
  retirement; no synthesized presentation acknowledgement.
- rust/src/lib.rs: safe owner-thread Rust wrapper with validated slices, bounded
  callback queue, actual frame IDs and geometry. C receives completed RGBA
  frontend output, never generates fake Denial frames.
- host_presenter.rs: actual Denial-specific adapter for ReadyOutputFrame and
  FlutterRuntime broker; patch4 integrates it into the real upstream build.
  It separates sink epoch from Denial topology epoch, enforces matching
  surface-generation and output, and retires broker slots when the actual
  underlying buffer release arrives. Caller/event-loop startup still needs wiring.
- rust/guest_smoke.rs: explicit real GNU/Linux Rust test client only (two
  independently generated test color frames, waits actual frame/release), not
  the official Denial Shell. Used to validate the Android Wayland/guest bridge
  without APT installation.

## Validation

1. Native C host test: real libwayland client connects to the Stage2 SHM server
   through AF_UNIX socketpair; verifies two exact RGB colors, xdg configure,
   real frame callback and buffer release IDs, resize, stale epoch rejection,
   and second frame. PASS.
2. Actual Rust wrapper host test uses the above C library + real Stage2
   libwayland server, verifies configure/frame/release. PASS.
3. Debian 13 GCC 14 cross compiler + libffi/Wayland static guest SDK:
   independently rebuilt; GNU AArch64 shared sink ELF and Rust smoke executable
   both built, load alignment 64 KiB, libc.so.6/ld-linux-aarch64.so.1 and max
   GLIBC_2.38 for sink, max GLIBC_2.34 for executable itself.
   These are GNU guest programs, **not** Android Bionic libraries.
4. Android dev APK exposes the smoke test as a clearly labelled Stage3
   development test. It is copied from assets into the app-private directory
   and executed through PRoot; no synthetic Android drawing. Android hardware
   execution remains unverified.

## Reproduction

Use the guest dependencies and cross wrapper described by vendor/README.md.
Set CC and WAYLAND_PREFIX to the compiler and the guest prefix, then:

    ./build-gnu-sink.sh
    RUSTC=/path/to/1.98/rustc ./build-rust-guest.sh

Rust must have aarch64-unknown-linux-gnu standard library installed. Host tests:
    
    WAYLAND_PREFIX=/path/to/host/wayland/prefix ./test-host.sh
    WAYLAND_PREFIX=/path/to/host/wayland/prefix RUSTC=/path/to/rustc ./test-rust.sh

Production use still requires actual Denial host startup, renderer/broker
integration, input forwarding and Flutter Mobile Shell runtime. No screenshot
or test pattern should be described as the official Denial desktop.
