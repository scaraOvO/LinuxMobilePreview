# Stage3A build results (December 31, 2026)

## Results

| Check | Result |
|---|---|
| Exact upstream `66938f648fd7c24134a5d5785a2374ff64d99d9f`, untouched research clone | verified |
| `git apply --check --whitespace=error-all` | PASS |
| `test-policy.sh`, Rust `1.98.0 (88d9e12ae 2026-08-18)` | PASS 4 actual source unit tests, 0 fail |
| `cargo +1.98.0 check --locked --features flutter --bin deniald` | **PASS**, 2m10s, dev profile, full true compositor and locked upstream dependencies |
| `cargo check --tests --bin deniald` | **PASS** (1m15s; test targets type-checked, not executed) |
| Link complete Denial executable, actual DRM hardware regressions, Android/host-presented startup, actual Flutter Mobile Shell | not run |

Full upstream cargo check had one warning: existing unused `WireBridge::update_windows_and_widgets` in untouched `src/bin/deniald/wire/encode.rs:181`. No compile error in modified code. This is type checking of the genuine Denial implementation, not an executable link or runtime validation.

## Host preparation (no system modifications)

Rust initially absent, installed exact 1.98.0 using official rustup into a workspace-local `RUSTUP_HOME`/`CARGO_HOME`. Cargo fetched the locked registry dependencies and Smithay revision `24647fc8d00131eb7f388efed26e35ea316b0018`.

First full check failed in `libudev-sys` because the host did not have `libudev.pc`. Debian 13 trixie snapshot packages dated 2026-12-21 were downloaded with APT's signature-checked metadata and unpacked using `dpkg-deb -x` to one private workspace directory, not installed into the system. Actual pkg-config versions from the extracted packages: libudev 257, libseat 0.9.1, libinput 1.28.1, gbm 25.0.7-2+deb13u1, egl 1.5, libdrm 2.4.124, xkbcommon 1.7.0; plus the matched Wayland/GL/X11 development libraries. Retest used `PKG_CONFIG_SYSROOT_DIR`, `PKG_CONFIG_LIBDIR`, `LIBRARY_PATH` pointing to these real extracted files.

```
# Paths are existing local Rust installation and extracted Debian packages.
export RUSTUP_HOME=/path/to/rustup CARGO_HOME=/path/to/cargo
export PATH="$CARGO_HOME/bin:$PATH"
export PKG_CONFIG_SYSROOT_DIR=/path/to/extracted-debian-root
export PKG_CONFIG_LIBDIR="$PKG_CONFIG_SYSROOT_DIR/usr/lib/x86_64-linux-gnu/pkgconfig:$PKG_CONFIG_SYSROOT_DIR/usr/share/pkgconfig"
export LIBRARY_PATH="$PKG_CONFIG_SYSROOT_DIR/usr/lib/x86_64-linux-gnu"
cd Denial/compositor
cargo +1.98.0 check --locked --features flutter --bin deniald
```

No dummy `.pc` files or fake system handles were used. Full Flutter engine, Android rendering and GPU behavior were not tested by this check.

## Stage3B (0001 + 0002)

| Check | Result |
|---|---|
| `verify-series.sh`: both patches sequentially `git apply --check` / apply to disposable exact upstream clone | PASS |
| `cargo +1.98.0 test --locked -p denial-core --no-default-features host_output::tests` | **PASS 4/4 actual upstream core tests**, 0 fail (actual AtlasPlan/RenderOutputPlan, resize/recreate generations, rejected input) |
| Full `cargo +1.98.0 check --locked --features flutter --bin deniald --tests` after applying both patches | **PASS** (1m09s; genuine complete Denial executable and test targets type-checked with same native dependencies) |
| EGL host storage/presenter and event-loop adapter, real independent Wayland client served by Denial Mobile, actual Android output | not implemented/tested yet |

Same one pre-existing unused method warning in untouched `wire/encode.rs`; no compile errors introduced. The test targets were type-checked, not run as a suite; the four focused actual denial-core tests were executed. No complete Denial binary linked or run in Android.
