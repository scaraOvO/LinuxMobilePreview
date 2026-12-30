# Pinned Denial upstream engine / Rust toolchain inspection

This directory is a **build and provenance preflight**, not a functioning Android port of Denial. It contains no copied release engine, Dart AOT binary or substitute Flutter SDK.

## Upstream identity and verified artifacts

- Denial source commit: `66938f648fd7c24134a5d5785a2374ff64d99d9f`; public prerelease tag v0.7.14.
- Official Denial Flutter fork: `https://github.com/denialwm/flutter.git`, branch `denial/3.50.3`, exact commit `d427f684692103d52943240a392c0d009e91987c`. The commit was reachable via GitHub's API; there were no standalone Flutter-fork GitHub releases in its release listing at inspection.
- SOURCE_LOCK.json pins upstream Flutter revision, Skia revision and depot_tools. The lock's SHA-256 and release's engine checksum are recorded in release-lock.json. Do not substitute stock Flutter, a different Dart snapshot encoder or a generic GTK engine: Denial uses the custom C embedder ABI.
- Direct raw fetch of the locked fork `engine/src/flutter/shell/platform/embedder/embedder.h` matched ABI checksum `b835fd3140b07bbe275489dbcbaa2bc9d4442c69cc407f0fd6bcfadc18225b0e`; checked-in Rust embedder bindings in Denial matched `8449e81a53e91ac337f11ba5932a15be0bda4006acd57f4984582b252d75a379`. Capability generation is `3.50.3.denial1`.
- Official upstream signed ARM64 Debian engine package and shell/compositor package from https://github.com/denialwm/denial/releases/tag/v0.7.14 were downloaded; SHA-256 matched the GitHub release digest for each and OpenPGP VALIDSIG matched the repository-pinned primary fingerprint AE4108FA5E91E26BE0EE331E0F5B3AD16E023091 via its signing subkey.
- The extracted engine SHA-256 exactly matches the upstream ARM64 committed expected checksum. It exports both standard FlutterEngine and DenialFlutterEngine custom ABI functions.
- Official `libapp.so` contains AArch64 Dart AOT snapshot exports `_kDartSnapshotBuildId`, `_kDartSnapshotData`, `_kDartSnapshotText`; actual Flutter assets and `.denial-ui-source.json` identify the same source commit, ABI generation and engine lock, with required native capability `pluginActionsV1`.

## Important blocker: upstream ICU metadata mismatch

The **authenticated engine .deb** includes ICU data whose SHA-256 is `319501bd0fdf9c9cb9926c0d0fd64ed95961118af700fbb4342981f088e73e8c`. The signed package's embedded manifest declares `325a86063d26334c2eabe1743cea073b612540fbf3d8fc2ef0b5708e3763a8c7`. Both extraction and repeat retrieval inspection show this mismatch. The signature authenticates the actual bytes but is not proof that metadata matches runtime expectations. The strict checker therefore fails closed. Do not edit the manifest to hide this discrepancy. The original ARM package continues to fail preflight, but the verified same-release x64 donor described below provides an explicit, static-only ICU candidate. Upstream manifest also reports `aarch64_hardware_verified: false`.

To reproduce retrieval and inspection, use Linux with curl, GnuPG, dpkg-deb, Python3, readelf:

    ./retrieve-guest.sh /path/to/new/output

The script verifies both package SHA-256 digests and signatures against the pinned official key fingerprint, extracts both into an isolated directory, checks the exact engine/AOT/lock identities and reports the above ICU mismatch with nonzero exit. It never installs packages, executes any guest code, changes system configuration or copies upstream binaries into the app. Do not distribute extracted official packages without their applicable GPL/MIT/BSD and dependency license/source obligations.

### Verified same-version ICU donor (opt-in candidate; no activation)

Additional signed official v0.7.14 engine packages were checked against their GitHub asset SHA-256 and detached OpenPGP signature. Their ICU payloads were compared:

| Official engine package | ICU bytes | ICU SHA-256 relative to exact lock |
| --- | ---: | --- |
| AArch64 Debian .deb | 10,822,000 | mismatch, `319501bd…e73e8c` |
| AArch64 Arch .pkg.tar.zst | 10,822,000 | same mismatch |
| amd64 Debian .deb | 864,880 | exact, `325a8606…a8c7` |
| x86_64 Arch .pkg.tar.zst | 864,880 | exact |
| x86_64 Alpine .apk | 864,880 | exact |

The matching x64 donors have the same source lock and ABI; the Debian amd64 donor's SOURCE_LOCK, manifest ABI, ICU digest, and full package SHA-256 are independently checked by the script. The data header in both inputs identifies the little-endian common ICU data format. The upstream cross-build path in tools/denial-pc explicitly chooses engine build output `icudtl.dat` for cross builds, instead of the SDK cache used in non-cross builds; the distribution manifests nevertheless repeat one expected ICU checksum for all architectures. This is consistent with packaging/provenance mismatch, not proof of a runtime bug or of runtime equivalence. Both official RPM signatures and package digests were also verified, but RPM payload extraction was unavailable with the installed parser, and is not used as evidence.

To deliberately construct an independently verifiable **ICU-only candidate**, after retrieval of the original ARM64 package extraction:

    ./retrieve-icu-candidate.sh /path/to/original/extracted/guest /path/to/new/candidate /path/to/donor/cache

The script downloads the same-version amd64 engine .deb and signature, checks the exact asset SHA-256 (recorded in release-lock.json), validates its OpenPGP fingerprint and manifest/source/ABI, then copies only the byte-exact ICU file into a new candidate directory. It never alters the original ARM package extraction, copies the amd64 engine, builds an APK, or rewrites metadata. Original/default checker refusal remains mandatory. Candidate validation must explicitly identify the signed donor; without it even the repaired data is rejected as not the original authenticated ARM bytes. A donor with wrong bytes or signature is rejected before creating a candidate. The candidate's static engine/AOT/header/ICU checks passed; real guest display, backend and device execution remain untested. 


## Linux vs Android ABI and session design

The official ARM64 Flutter engine is Linux glibc, needs `libc.so.6`, `libdl.so.2`, `libpthread.so.0`, `libm.so.6`, `ld-linux-aarch64.so.1`, and `libfontconfig.so.1`, with GLIBC_2.17/2.18 symbols. The official `deniald` and `denialctl` use `/lib/ld-linux-aarch64.so.1`; deniald requires glibc 2.39 and libgbm, libseat, udev, libinput, xkbcommon, libgcc and libm. Debian 13 ARM64 is an appropriate guest libc base; Android Bionic `/system/bin/linker64` cannot load these glibc binaries into the app. Renaming ELF files to .so or patching NEEDED/loader names is not ABI compatibility.

In official packages the desktop session's Exec is `/usr/bin/denial-session`. The script accepts `DENIAL_SHELL_PROFILE=mobile` and passes the Flutter bundle into deniald, but also checks that no Wayland compositor is already active and requires DRM output device, render device/seat and system services. It is not a nested Wayland client of DenialDroid. Cargo's `flutter` feature depends on `kms`; `nested` selects a winit/GLES topology demo called denial-nested, not the full Denial Flutter mobile compositor. The official Debian packages contain no denial-nested target. No Android/Bionic Denial compositor binary was found in the official release assets.

Thus a true port still needs an actual rootless graphics/output backend replacing direct DRM/KMS/seat/udev/input assumptions, an adapted Flutter surface/render/texture and task runner, Vulkan or GLES transport as required by the fork, Android permissions/lifecycle, and a build from locked genuine Denial source. A GNU/Linux guest strategy may preserve ABI, but still needs the backend adaptation and full runtime validation; simply launching the upstream system session inside PRoot is not a solution.

## Flutter source build prerequisites

`./fetch-pinned-sources.sh NEW_SOURCE_DIRECTORY` is opt-in, fetches each exact revision and verifies Git commits, tracked lock, custom embedder header and Rust binding checksums. It deliberately does not synchronize the huge engine dependency closure or compile. The full build needs Git, Python/vpython, gclient/depot_tools/CIPD pinned by Flutter DEPS, GN, Ninja, host clang, engine dependencies, Dart SDK 3.14.3, matching host compiler/gen_snapshot and real target sysroot. The upstream Linux ARM64 guide uses a Debian sysroot and Linux GN flags, not Android NDK. Flutter generation must come from the locked fork; no mismatched stock SDK.

The exact pinned fork GN script was inspected and has `--android`, `--android-cpu=arm64`, `--embedder-for-target`, `--slimpeller`; the embedder BUILD.gn defines `flutter_engine_library` for `libflutter_engine.so` and an Android embedder archive. These are promising upstream build-graph entrypoints, **not** a validated Denial Android port or built engine. A future isolated source build must first synchronize the locked dependency graph and use the Android NDK/sysroot pinned by that graph. Generate Android release GN graph with the above mode/CPU/embedder flags, confirm custom Denial extension symbols and C header ABI, and verify 16KiB LOAD alignment, Bionic dynamic dependencies, no GLIBC version symbols, matching Dart AOT and ICU. Upstream custom engine may need Android-specific changes; this was not attempted.

## Verified Rust Android native toolchain

Denial pins Rust 1.98.0. The official Rust distribution manifest dated 2026-08-20 includes the aarch64-linux-android target. An isolated Rustup minimal install of 1.98.0 plus this target was performed and the host Rust std test and Android NDK r28c API26 cdylib cross-link passed. The latter exported its C ABI symbol, linked only Android libc.so and libdl.so, with 16 KiB-aligned PT_LOAD and no GLIBC version references. This is **only** a Rust toolchain/linker smoke test, not Denial itself.

For an existing verified official rustup installation (developer-selected isolated RUSTUP_HOME/CARGO_HOME recommended):

    rustup toolchain install 1.98.0 --profile minimal
    rustup target add aarch64-linux-android --toolchain 1.98.0
    ./rust-preflight.sh /path/to/android-ndk-r28c /path/to/output

Device testing and any genuine port remain outstanding. Do not package the smoke library as a finished shell.
