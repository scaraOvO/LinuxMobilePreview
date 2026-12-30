# DenialDroid native PRoot runtime

ARM64 Android 26+ native executables; Android app must extract native libraries.
No root, full CPU emulation or external Termux installation required.
PRoot emulates system calls/filesystem paths using ptrace, not CPU instructions.
It is **not a security boundary** from the app UID.

Source:
- PRoot: https://github.com/termux/proot at 38186ea7fbdd3b2dafdac8c60d441b4933694109, GPLv2 or later. Original source archive and local ARM64-only patch are included.
- libandroid-shmem: https://github.com/termux/libandroid-shmem release v0.7, BSD-3-Clause. Upstream archive and local patch are included. The patch uses app-private PROOT_TMP_DIR, names abstract sockets by effective app UID and validates peer UID before sharing descriptors.
- libtalloc 2.6.0: https://www.samba.org/ftp/talloc/talloc-2.6.0.tar.gz, LGPL-3.0-or-later (see actual LICENSE). Official Termux binary package libtalloc_2.6.0_aarch64.deb, SHA256 9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d, with corresponding upstream source and Termux build recipe. Original downloaded .deb in source bundle. Only ELF dynamic string table SONAME and RUNPATH are changed in DenialDroid's runtime copy (libtalloc.so.2 -> libtalloc.so, hardcoded Termux prefix -> $ORIGIN).
- Android NDK r28c used for PRoot, loader and libandroid-shmem. Termux package was built using NDK r30.
- All four runtime ELF files have PT_LOAD segment alignment 0x4000.

## Rebuild
Run `./build-runtime.sh /absolute/path/android-ndk-r28c /path/to/project/app/src/main/jniLibs/arm64-v8a` on Linux x86_64 with Python3, GNU make, dpkg-deb, GNU readelf, patch and tar. The script uses the supplied source archives and the original Termux .deb. Build output can differ in BuildID, but checks ensure native ARM64 and 16 KiB load alignment. To rebuild libtalloc from source, use the bundled Termux build recipe with upstream Termux packaging tooling and NDK. Original package index URL: https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb.

## Run
- App path `applicationInfo.nativeLibraryDir/libproot.so`, executable via ProcessBuilder or native exec.
- Env: `PROOT_LOADER=<nativeLibraryDir>/libproot_loader.so`, `PROOT_TMP_DIR=<private directory>` (create before launch). Use `PROOT_NO_SECCOMP=1` if necessary on kernels whose ptrace feature support differs. No com.termux prefix needed.
- No host LD_PRELOAD or guest LD_LIBRARY_PATH should be inherited. Binary links to bundled shared libraries through $ORIGIN.
- Example: `libproot.so -0 -r <rootfs> -b /dev -b /proc -w /root /usr/bin/env -i HOME=/root PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin TERM=xterm-256color /bin/sh -l`.
- Guest rootfs must be AArch64 Linux, its own /proc,/dev,/tmp,/root created. Host device/app ptrace policy can still prevent operation; runtime has been cross-built and inspected, not tested on physical Android hardware.
