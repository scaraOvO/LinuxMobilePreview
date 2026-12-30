#!/bin/sh
# Build guest GNU/Linux AArch64 presentation library. Not Android Bionic.
set -eu
here=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
CC=${CC:?set CC to Debian ARM64 GNU cross compiler/wrapper}
prefix=${WAYLAND_PREFIX:?set WAYLAND_PREFIX to guest static Wayland/libffi prefix}
proto="$here/../../graphics/vendor/protocols"
out=${1:-"$here/prebuilt/arm64/libdenialdroid_present.so"}
mkdir -p "$(dirname "$out")"
"$CC" -O2 -std=c11 -fPIC -fstack-protector-strong -Wall -Wextra -Werror \
 -I"$prefix/include" -I"$proto" -I"$here" \
 -shared "$here/denial_present.c" "$proto/xdg-shell-protocol.c" \
 "$prefix/lib/libwayland-client.a" "$prefix/lib/libffi.a" \
 -lm -pthread -Wl,-z,defs -Wl,-z,max-page-size=65536 -Wl,-soname,libdenialdroid_present.so -o "$out"
readelf -h "$out"|grep AArch64
readelf -lW "$out"|awk '/ LOAD / {print; if($NF!="0x10000"&&$NF!="0x4000")bad=1;seen=1} END{exit (!seen||bad)}'
readelf -d "$out"|grep NEEDED
