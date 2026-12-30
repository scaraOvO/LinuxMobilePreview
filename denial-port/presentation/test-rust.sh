#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
root="$here/../.."
WD=${WAYLAND_PREFIX:-$root/../graphics-build/host/prefix}
PROTO="$root/graphics/vendor/protocols"
RUSTC=${RUSTC:-rustc}
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
cc -O2 -fPIC -shared -Wall -Wextra -Werror -I"$WD/include" -I"$PROTO" \
 "$here/denial_present.c" "$PROTO/xdg-shell-protocol.c" -L"$WD/lib" -lwayland-client -lffi -lm -pthread -o "$out/libdenialdroid_present.so"
cc -O2 -fPIC -shared -DDDW_TEST -I"$WD/include" -I"$PROTO" \
 "$root/graphics/server/dd_wayland.c" "$PROTO/xdg-shell-protocol.c" -L"$WD/lib" -lwayland-server -lffi -lm -pthread -o "$out/libddw_test.so"
"$RUSTC" --edition=2024 --crate-name denial_host_presentation --crate-type rlib "$here/rust/src/lib.rs" -L native="$out" -l dylib=denialdroid_present -o "$out/libdenial_host_presentation.rlib"
"$RUSTC" --edition=2024 "$here/rust/host_smoke.rs" --extern denial_host_presentation="$out/libdenial_host_presentation.rlib" -L native="$out" -l dylib=ddw_test -o "$out/smoke"
LD_LIBRARY_PATH="$out" timeout 20 "$out/smoke"
