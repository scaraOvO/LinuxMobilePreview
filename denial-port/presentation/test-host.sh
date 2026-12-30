#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
root="$here/../.."
WD=${WAYLAND_PREFIX:-$root/../graphics-build/host/prefix}
PROTO="$root/graphics/vendor/protocols"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
cc -O2 -std=c11 -Wall -Wextra -Werror -DDDW_TEST \
  -I"$WD/include" -I"$PROTO" -I"$root/graphics/server" \
  "$here/denial_present.c" "$here/test_present.c" "$root/graphics/server/dd_wayland.c" \
  "$PROTO/xdg-shell-protocol.c" \
  -L"$WD/lib" -lwayland-server -lwayland-client -lffi -lm -pthread -o "$out/test-presentation"
timeout 20 "$out/test-presentation"
