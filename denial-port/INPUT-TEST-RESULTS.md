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

## Official on-screen keyboard service (patch 0016)

The host-presented event loop had never invoked upstream's
`flutter_service_sync::synchronize_shell_keyboard`. The official Flutter
AOT bridge accepted input intents into its real bounded KeyboardCommand
queue, but the separate host loop never drained those intents. The same
upstream native DRM/KMS loop invokes this service. Patch 0016 adds it to the
host loop after authentication and actual Flutter input-layout/focus
synchronization, before delivering the Flutter input batch and flushing real
Wayland clients. It uses the existing upstream Smithay seat, XKB key
transitions, text-input and Flutter-editor transactions, not Android keyboard
emulation. The software-keyboard touch hit test already preserves client
focus. No change to authentication or sandbox policy.

Validation: strict `verify-series.sh` succeeds for all 16 patches on the
pinned upstream commit; `test-host-keyboard-service.py` verifies the real
host event loop, queue drain and native service dispatch ordering. This
structural regression is not a device interaction test. APK packaging must
use a freshly cross-built deniald containing the startup marker
`official shell keyboard service active in host-presented session`; the
asset preparation script rejects stale binaries.

Device verification needed: open Settings and focus a text field, type
ordinary characters, then Backspace and Enter with Denial's keyboard; open
Kitty and type a harmless command such as `echo keyboard-ok`, then Enter.
Check that the focused client receives it, opening the on-screen keyboard
does not change that focus, and the lock boundary does not leak input to
a previously focused application. Characters unavailable in the active
keyboard layout require a client capable of the upstream text-input
protocol. No Android hardware verification is claimed for this patch.

- Fresh complete `cargo +1.98.0 build --locked --features flutter,host-presented
  --bin deniald --target aarch64-unknown-linux-gnu`: passed in 2m04s
  (four pre-existing unused-code warnings). Debian trixie InRelease signature
  and amd64/arm64 package index SHA256 verified; all previously pinned cross
  link-library hashes match the fetched packages.
- Prepared real stripped ARM64 GNU PIE asset: four PT_LOAD segments aligned
  to 64 KiB, genuine GNU interpreter, DT_NEEDED real transport library and
  matching `dwp_enable_touch` dynamic ABI; new OSK service marker verified.
  Actual executable returned usage with exit 0 under test-only QEMU user-mode
  translation on x86_64 build host. The Android runtime/target binary remains
  native ARM64 and does not use QEMU.
  SHA256: `e1dc90ae8fad561e2722befa8e3ca30636a014e0d246eafc93e07a4ee1112818`.

- Actual upstream ARM64 GNU Rust unit test
  `wire::tests::host_osk_queue_delivers_text_and_named_keys_in_order` passed
  via test-only QEMU user-mode runner on the x86_64 build host (1/1).
  The test uses genuine FlatBuffers WireBridge decode/queue/drain and checks
  Text, BackSpace, Return and Shift press/release order. This does not
  substitute for a physical Android keyboard test.

## Settings and wallpaper control (patch 0017)

Pinned upstream Settings source `denial-apps` revision
`cdd88e03da1fd0234648dd07ac9625e5ea92ddb5` defines the exact error
"Denial does not answer" in its official wallpaper control library,
which sends `settings.document.get` and `settings.document.apply` to
`DENIAL_SOCKET` (default `$XDG_RUNTIME_DIR/denial/control.sock`). Official
Settings also listens for `settings.document.subscribe`. Previous
HostPresented execution had omitted the upstream private control socket
and passed no socket to the original application launcher.

0017 starts the real upstream OutputControlServer under the existing
private runtime directory (0700 subdirectory, 0600 socket), attaches its
real Calloop channel to the genuine host session's RuntimeState, passes
the actual socket path to FlutterLauncher, invokes the original
SettingsManager's revision-checked write/commit and Flutter notification
flow, and publishes revisioned settings to subscribers. Scene synchronization
also receives the real publisher, so wallpaper-status metadata reflects
actual windows, never synthetic wallpaper pixels. Read-only
`outputs.get` reports the negotiated host geometry with all hardware
mutations disabled; host mode explicitly allows only document get,
apply and subscribe, wallpaper status, and read-only output geometry.
Physical output/gamma/color/brightness/audio or other host-unimplemented
services return unavailable, rather than claiming success or timing out.
Upon lock, queued settings requests are rejected before the native
dispatcher. Existing socket permissions and normal DRM/KMS behavior
remain intact.

Strict apply of all 17 patches and
`python3 test-host-settings-service.py /path/to/patched/Denial` passed.
This source integration check verifies actual socket startup/launcher
configuration, event routing, persistent revision/Flutter response and
lock/hardware boundaries. The new socket unit test exercises genuine
Unix IPC/permission/queue/subscription behavior with a test receiver;
an Android device is still required to prove that PRoot socket binding,
physical touch, wallpaper display and settings persistence work together.

- Complete 0017+0016 locked/offline ARM64 GNU cross-build passed (1m52s,
  four pre-existing warnings). Prepared the final genuine stripped ELF;
  64 KiB PT_LOAD, GNU interpreter, real transport ABI and the unique
  keyboard/settings integration markers checked. Actual final stripped
  executable `--help` exits 0 with the test-only user-mode runner.
  Final asset SHA256:
  `9e8e40267bda10e07237798e988cdf24206ef2f69e1efdd9fec1fa9db334395a`.

- The 0017 genuine Unix socket integration test
  `host_settings_socket_serves_documents_and_rejects_hardware` is included
  in the source patch and cross-compilation of the test harness was started.
  It is not counted as a passed test until execution completes.

### Additional 0017 test limitation

The optional real Unix-listener test was executed on the cross-build host,
but the environment rejected `socket(PF_UNIX, SOCK_STREAM|SOCK_CLOEXEC)`
with EPERM, before the listener could bind (confirmed by the test-only
runner system-call trace). This is not counted as a pass and is not evidence
of an Android-specific settings failure. The genuine service still needs
physical-device verification.

## Mobile built-in keyboard avoidance (patch 0018)

The upstream Flutter AOT already reports the keyboard panel's real settled
logical height and animation duration via `KeyboardCommand::PanelMotion`.
The genuine Rust dispatcher delivers this to `WaylandFrontend::set_keyboard_height`,
which selects the actually focused mobile window, configures the existing
Wayland toplevel above the keyboard and restores the previous focused window
when the target changes or the panel closes. The previous Android host
profile inherited upstream's disabled default `osk.resizeApps=false`,
preventing this resize policy from being selected.

0018 makes resizeApps true in **the host-presented settings native default
layer only**. Thus old cached Flutter default false is overridden, normal
Denial DRM sessions retain the upstream default, and an explicit persisted
user setting false remains respected. The original SettingsManager handles
the real settings document, revision, default layering and UI projection.
Old user files save only differences from the then-effective defaults, so
a user who never explicitly changed resizeApps follows the updated host
default. This avoids destructive changes to existing Debian or settings.
The Shell can also still turn the setting off explicitly.

The actual mobile geometry code now shares `keyboard_adjusted_mobile_geometry`
to keep the same width and upper/status-bar edge, reduce only the covered
height, restore original geometry on close and clamp malformed/excessive
heights. PanelMotion updates mark the real scene dirty, so the official
Flutter AOT and hit-test projections receive fresh authoritative geometry.
Full-screen requests and clients implementing Denial's own keyboard-insets
protocol retain existing upstream handling instead of getting double
resized. Ordinary terminals such as Kitty and foot are targeted through
the keyboard-focus policy, not per-app simulated text overlays.

Strict application of all 18 patches and the keyboard-avoidance structural
test passed. New regression tests exercise the real SettingsManager's old
default migration and explicit off persistence; actual geometry arithmetic;
and the original xdg_toplevel.configure path with keyboard open and close.
Device verification remains required: open terminal, type and enter a
command with the built-in keyboard, ensure the real prompt remains visible,
hide the keyboard and confirm original terminal height resumes.

- 0018 complete locked/offline ARM64 GNU build passed in 2m26s (four existing
  unused-code warnings); final stripped binary passes GNU interpreter,
  64 KiB PT_LOAD ABI, actual presentation dependency, 0016/0017/0018
  integration markers and test-only executable usage check.
  Final SHA256:
  `7cf8f0839bc11d6787599d70086713154cc4af2faeda1b23523ef9ad18458ae6`.
- Actual GNU ARM64 Rust unit tests **3/3 passed** on the x86_64 build
  host with the test-only user-mode runner:
  - `host_keyboard_resize_defaults_upgrade_old_profile_and_preserve_explicit_choice`:
    SettingsManager old cached false default upgrades to true, and a
    subsequent explicit user false persists across process reload.
  - `host_mobile_keyboard_reduces_client_geometry_and_restores_on_hide`:
    actual geometry helper retains top/width, reserves 350 logical px,
    restores the full original height and clamps an excessive height.
  - `host_mobile_keyboard_open_and_hide_send_real_xdg_configures`:
    actual Smithay Wayland protocol socketpair and XDG toplevel configure
    produce 480×1000 → 480×650 → 480×1000. No physical Android
    device or runtime emulation is claimed.
