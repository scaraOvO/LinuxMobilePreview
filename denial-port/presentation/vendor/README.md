# Guest-side GNU/Linux ARM64 Wayland client dependencies

This SDK is **not** the Android Bionic SDK. It is for the native Linux/PRoot guest-side xdg_toplevel SHM presentation sink. Wayland client 1.23.1 and libffi 3.4.8 were built from the same official upstream source archives already included in `graphics/vendor/source/` (licenses and SHA256SUMS preserved there). The generated xdg-shell headers/private code are in `graphics/vendor/protocols/`. The checked-in `gnu-arm64/` contains PIC static client archives and headers (not copied Android binaries).

## Toolchain

Linux x86_64 Debian 13 host. GCC 14.2.0-19cross1 and binutils 2.44-3, glibc ARM64 cross sysroot 2.41-11cross1, Linux headers 6.12.38-1cross1. Official Debian 13 trixie binary-amd64 Packages.xz SHA256 `be3d7d96a040eda0505c1808cccc67f183bbc05dff0842c50f88e6c396557412` matches signed InRelease (validated with Debian archive keyring). The downloaded cross packages and versions, official paths, byte sizes and exact SHA256 digests are pinned in cross-lock.json; no system install. No QEMU was used. Relocatable compiler wrapper points at isolated extracted toolchain/sysroot.

On Debian 13 host (existing GCC and libgmp/libmpfr/libmpc/libisl/libjansson/libzstd/binutils host dependencies), install Meson, Ninja, Python3, pkg-config, GNU make, tar, curl, dpkg-deb, readelf. Build native host scanner/libraries first using `graphics/vendor/source/build-wayland.sh` (or use an existing verified Wayland 1.23.1 host prefix). Then:

    ./build-gnu-wayland.sh /path/to/new-gnu-build /path/to/host/prefix

Use the resultant `aarch64-linux-gnu-gcc` wrapper. For Wayland client C code + xdg-shell protocol source:

    aarch64-linux-gnu-gcc -I/path/to/prefix/include -I/path/to/protocols \
      sink.c /path/to/protocols/xdg-shell-protocol.c \
      -L/path/to/prefix/lib -lwayland-client -lffi -lm -pthread \
      -Wl,-z,defs -Wl,-z,max-page-size=65536 -o sink

Actual linked guest smoke executable: ELF64 AArch64 PIE, /lib/ld-linux-aarch64.so.1 interpreter, only dynamic libc.so.6, GLIBC versions through 2.38, PT_LOAD alignment 0x10000 (64 KiB, also suitable on 4/16 KiB hardware). It was not executed on host or device. Debian 13 glibc 2.41 is compatible; Android Bionic cannot execute it directly. This validates toolchain and linker integration only, not actual displayed Denial frames.
