#!/bin/sh
set -eu
cd "$(dirname "$0")"
: "${WAYLAND_PREFIX:=../../../graphics-build/host/prefix}"
: "${PROTOCOLS:=../vendor/protocols}"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
build() {
    cc -std=c11 -g -O2 -Wall -Wextra -Werror -DDDW_TEST -I"$WAYLAND_PREFIX/include" -I"$PROTOCOLS" dd_wayland.c test_wayland.c "$PROTOCOLS/xdg-shell-protocol.c" "$@" -L"$WAYLAND_PREFIX/lib" -lwayland-server -lwayland-client -lffi -lm -pthread -o "$out/test-wayland"
    timeout 20 "$out/test-wayland"
}
build
build -DDDW_ENABLE_TEXT_INPUT "$PROTOCOLS/text-input-unstable-v3-protocol.c"
