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

## Stage3C (0001 + 0002 + 0003)

| Check | Result |
|---|---|
| Three-patch series against exact upstream | PASS, sequential apply/check in throwaway clone |
| Actual `denial-core` host_output unit tests | PASS **5/5 executed** |
| Full `cargo +1.98.0 check --locked --features flutter --bin deniald --tests` | PASS (1m19s, existing dead-code warning only) |
| `probe-host-gles.sh` (exact production helper source + actual `GlApi`, real software Mesa EGL/GLES3) | **PASS twice**, EGL 1.5, llvmpipe LLVM 19.1.7 256-bit; exact FBO allocation and colored 2x2 RGBA readback/flip |
| Full `deniald` ignored EGL test binary | Build attempted, stopped intentionally after focused real Mesa probe passed; **test not run** |
| Genuine Denial engine running real Mobile Shell, HostPresented event loop/renderer sink on Android | NOT RUN / NOT WIRED YET |

Frozen local source commit `0ca80dd7c4aff435d5cd9b3a89b1a905cfef6e56`. SHA256 patch1 `41b7dd594c118ccb563a2b85985e4d44c4e01abadaf9b9450286d558f66bd8e0`, patch2 `603bcd2da127da393f4d5bad0dec5ce5f60431b191382060a97cb2d792f90893`, patch3 `927fb6ac535d851742d7024433bc74263b1c4382651a8f5ac53ee5009ae7ecab`.

No source changes after commit freeze. Stage3C uses actual CPU RGBA source pixels (and protects private content in Debug logging), not a simulated compositor or GPU benchmark result; software llvmpipe is explicitly not hardware acceleration. The focused probe avoids full deniald linking by using test descriptor/cleanup types but includes the actual production allocation/readback module and GL loader; it does not test the newly added Smithay factory or full engine/runtime.

## Stage3D (0001 + 0002 + 0003 + 0004)

- Patch4 integrates actual ReadyOutputFrame host RGBA handoff into a Rust
  HostPresenter event-loop adapter. It validates HostOutput surface_generation
  and topology_epoch separately from the nested sink epoch, copies to a genuine
  Wayland SHM client, calls actual FlutterRuntime.publish_output() and release_output()
  only in their matching lifecycle, and distinguishes frame callback from
  physical scanout. No fake DRM objects or fake acknowledgements.
- Full locked genuine Denial cargo check --offline --features
  flutter,host-presented --bin deniald --tests: PASS (2m25s); only original unused
  wire/encode method warning. Test targets typechecked, not full runtime execution.
- Actual C sink and Rust wrapper host tests PASS, real xdg configure, SHM descriptor
  passing, exact pixels, host resize and stale epoch refusal, frame/release IDs.
- Native guest Debian GNU AArch64 lib + Rust smoke CLI built with GCC 14 and
  Rust 1.98.0: 64KiB ELF alignment, glibc 2.38 max (sink), glibc 2.34 (client),
  no QEMU or Android Bionic substitution. No physical guest execution yet.
- Remaining: actual host startup/event-loop and pool recreation wiring, seat/input
  mapping and Flutter Mobile Shell runtime verification. Cargo check is not a
  complete link or a running Android Denial build.

### Dev10
Fresh direct Android SDK/NDK/Kotlin/D8 build: 13 JVM tests passed. Four Python compatibility-policy tests passed. APK signed by the same Dev4–9 preview certificate; 16 KiB zipalign verification passed. Dev9 physical-device logs verify actual guest Turnip/Zink compositor and both D-Bus replies; Dev10 mixed application mode is not yet physically tested. No Denial Rust binary changes in Dev10.

### Dev11
Fresh direct Android SDK/NDK/Kotlin/D8 build: 21 JVM tests passed (previous 13 + 5 geometry + 3 log), 4 existing Python compatibility-policy tests passed. Same Denial and Mesa artifacts as Dev10. True immersion and document-picker interactions require Android hardware validation; no claims of device test.

### Dev12 Android host recovery
Fresh direct Android build produced an APK with a normal window (adjustResize), an explicitly optional immersive setting, local exception capture and Android historical process-exit diagnostics. 21 JVM tests and 4 existing Python tests passed. Manifest package, MainActivity, GraphicsActivity and PreviewApplication class names checked. No attached Android device; no end-to-end launch claim.
### Dev12 guest rendering
15 upstream patches applied cleanly to pinned commit; full ARM64 GNU deniald compiled with official Rust 1.98 and locked dependencies. Actual extracted production helper tested with Mesa GLES3: dirty PBO, row length, skip rows/pixels and alignment restored; exact 16 RGBA bytes and invalid-size rejection. Sparse alpha test passes. The new 51 MiB stripped AArch64 guest ELF SHA-256 is 152de02d3bafb64066275729120363298ddd6c220c644b734678daba1bec57a8, GNU loader, PT_LOAD 64KiB, real presentation library and touch ABI verified. APK combines newly compiled Dev12 host classes with final guest artifact, compares every asset and signed certificate. No Snapdragon window visibility claim before device validation.

### Dev13
Real Dev12 device evidence: both pure software and mixed Shell GPU/application software show windows; all-Turnip application path remains transparent. Dev13 uses actual Mesa WSI buffer blit/SHM copy selection only if an independently cross-built GNU AArch64 EGL client verifies hardware renderer, actual GL readback, frame feedback and host server receives both real expected colors in order. The probe ELF links GNU libc, genuine EGL/GLES and Wayland libraries, SHA256 6db90566206adc5b21467f7fc185a018c43735b9c27a25c45283d10fa143782a. Host actual llvmpipe Wayland integration: frame callbacks 1,2, SHM color sequence mask=3, child exit 0 (explicit host-only software renderer acceptance). Native verifier unit tests and existing Wayland protocol tests pass. 21 JVM tests passed. No physical Snapdragon all-GPU test yet.

### Dev14
Authentic Dev13 Snapdragon evidence: EGL hardware window GL readback and both Wayland callbacks succeeded, host SHM sequence mask=0; compatibility fallback showed nonzero alpha Settings buffer. Backported upstream Mesa KGSL allocation flag detection and a forced-GPU CPU-present uncached coherent WSI preference; wait error propagated; mapped pixel trace limited to test process. Cross-built only Vulkan ICD, 703/703 compilation targets using verified Mesa 26.1.0 and signed Debian ARM64 dependencies. Actual ELF SHA256 4c792eca07cd3c230ab8caf5abfb9c939c2e304c0af33e44a420b4c3b309a51c; 16KiB LOAD and Vulkan ICD exported symbols checked. Verified isolated archive SHA256 8dec1a5c531c2b1bd1e817f5a8c7069c6e35e7bc07037c6d0a6788d7826c24a7. Real archive install/reuse/tamper rejection passed without modifying old driver; production memory selection regression harness passed. 21 Android JVM tests and 5 Python guest policy tests passed. Original renderer retained, experimental new ICD used only for child apps after actual hardware probe. Device remains untested for Dev14.
