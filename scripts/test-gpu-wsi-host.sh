#!/usr/bin/env bash
# Host protocol integration only, not GPU hardware validation.
# Requires native Wayland/EGL/GLES dev libraries; accepts test-only llvmpipe.
set -euo pipefail
P=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d);trap 'rm -rf "$T"' EXIT
X="$P/graphics/vendor/protocols"
# The shipped ARM64 ELF is built from the unchanged hardware-required source.
sed 's/REQUIRE(renderer\&\&(strstr(renderer,"Turnip")||strstr(renderer,"Adreno"))\&\&!strstr(renderer,"llvmpipe")\&\&!strstr(renderer,"lavapipe"),"actual hardware renderer required")/REQUIRE(renderer\&\&strstr(renderer,"llvmpipe"),"host software test renderer required")/' "$P/graphics/guest/gpu-wayland-probe.c" > "$T/host-probe.c"
grep -q 'host software test renderer required' "$T/host-probe.c"
# Optional prefix for Debian extracted native development packages.
extra=()
if [[ -n "${HOST_INCLUDE:-}" ]];then extra+=("-I$HOST_INCLUDE");fi
if [[ -n "${HOST_LIB:-}" ]];then extra+=("-L$HOST_LIB");fi
cc -Wall -Wextra -Werror "${extra[@]}" -I"$X" "$T/host-probe.c" "$X/xdg-shell-protocol.c" -lEGL -lGLESv2 -lwayland-egl -lwayland-client -o "$T/host-probe"
cc -DDDW_TEST -O2 -Wall -Wextra -Werror "${extra[@]}" -I"$X" -I"$P/graphics/server" "$P/graphics/server/dd_wayland.c" "$X/xdg-shell-protocol.c" "$P/graphics/server/test_gpu_wsi_server.c" -lwayland-server -lffi -lm -pthread -o "$T/test-server"
EGL_PLATFORM=wayland LIBGL_ALWAYS_SOFTWARE=1 XDG_CACHE_HOME="$T/cache" timeout 20 "$T/test-server" "$T/host-probe"
