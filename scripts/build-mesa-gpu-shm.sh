#!/usr/bin/env bash
# Build upstream Mesa for GNU/Linux ARM64 without depending on Android Bionic.
# Needs a Debian ARM64 sysroot, cross compiler, Meson >=1.4, Ninja, Mako,
# glslangValidator, spirv-tools, Wayland scanner, flex, bison and pkg-config.
# Caller-provided cross.ini must point to target libs and native build tools.
set -euo pipefail
[[ $# == 3 ]] || { echo "Usage: $0 SOURCE_TAR_XZ CROSS_INI BUILD_DIR" >&2; exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
archive=$(realpath "$1"); cross=$(realpath "$2"); build=$(realpath -m "$3")
printf '%s  %s\n' a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19 "$archive" | sha256sum -c
mkdir -p "$build"
tar -xJf "$archive" -C "$build"
src="$build/mesa-26.1.0"
(cd "$src"; patch -p1 --fuzz=0 < "$P/third_party/mesa-26.1.0/patches/0001-kgsl-wsi-coherent-copy.patch"; patch -p1 --fuzz=0 < "$P/third_party/mesa-26.1.0/patches/0002-zink-shm-readback.patch")
meson setup "$build/out" "$src" --cross-file "$cross" --prefix=/opt/denialdroid/mesa-gpu-shm1 --libdir=lib --buildtype=release --wrap-mode=nodownload \
 -Dplatforms=wayland -Dgallium-drivers=zink -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl -Dglx=disabled -Degl=enabled -Dgbm=disabled -Dllvm=disabled -Dvideo-codecs= -Dgallium-va=disabled -Dgallium-rusticl=false -Dbuild-tests=false -Dvalgrind=disabled -Dlibunwind=disabled
ninja -C "$build/out" -j"${JOBS:-4}"
DESTDIR="$build/install" ninja -C "$build/out" install
"$P/scripts/package-mesa-gpu-shm.sh" "$build/install/opt/denialdroid/mesa-gpu-shm1" "$P/app/src/main/assets" "${STRIP_ARM64:-aarch64-linux-gnu-strip}"
