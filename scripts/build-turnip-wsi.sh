#!/usr/bin/env bash
# Rebuild only the patched KGSL Vulkan ICD; keep the original proven Zink/EGL.
set -euo pipefail
[[ $# == 3 ]] || { echo "Usage: $0 MESA_TAR_XZ CROSS_INI BUILD_DIR" >&2;exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
archive=$(realpath "$1");cross=$(realpath "$2");build=$(realpath -m "$3")
printf '%s  %s\n' a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19 "$archive"|sha256sum -c
mkdir -p "$build"
tar -xf "$archive" -C "$build"
src="$build/mesa-26.1.0"
patch --fuzz=0 -p1 -d "$src" < "$P/third_party/mesa-26.1.0/patches/0001-kgsl-wsi-coherent-copy.patch"
meson setup "$build/out" "$src" --cross-file "$cross" --prefix=/opt/denialdroid/mesa-turnip-wsi1 --libdir=lib --buildtype=release --wrap-mode=nodownload \
 -Dplatforms=wayland -Dgallium-drivers=[] -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl -Dglx=disabled -Degl=disabled -Dgbm=disabled -Dllvm=disabled -Dvideo-codecs= -Dgallium-va=disabled -Dgallium-rusticl=false -Dbuild-tests=false -Dvalgrind=disabled -Dlibunwind=disabled
ninja -C "$build/out" -j"${JOBS:-6}"
DESTDIR="$build/install" ninja -C "$build/out" install
"$P/scripts/package-turnip-wsi.sh" "$build/install/opt/denialdroid/mesa-turnip-wsi1" "$P/app/src/main/assets" "${STRIP_ARM64:-aarch64-linux-gnu-strip}"
