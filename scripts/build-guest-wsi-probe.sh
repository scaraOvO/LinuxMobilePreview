#!/usr/bin/env bash
set -euo pipefail
P=$(cd "$(dirname "$0")/.." && pwd)
: "${CC_ARM64:?GNU ARM64 compiler wrapper required}"
: "${SYSROOT:?Debian ARM64 sysroot required}"
lib="$SYSROOT/usr/lib/aarch64-linux-gnu"
"$CC_ARM64" --sysroot="$SYSROOT" -L"$lib" -I"$SYSROOT/usr/include" -I"$P/graphics/vendor/protocols" -Wall -Wextra -Werror -O2 -fPIE -pie -Wl,-z,max-page-size=16384 -Wl,-rpath-link,"$lib" "$P/graphics/guest/gpu-wayland-probe.c" "$P/graphics/vendor/protocols/xdg-shell-protocol.c" -lEGL -lGLESv2 -lwayland-egl -lwayland-client -o "$P/denial-port/presentation/prebuilt/arm64/gpu-wayland-probe"
readelf -h "$P/denial-port/presentation/prebuilt/arm64/gpu-wayland-probe"|grep AArch64
readelf -lW "$P/denial-port/presentation/prebuilt/arm64/gpu-wayland-probe"|grep 'ld-linux-aarch64'
