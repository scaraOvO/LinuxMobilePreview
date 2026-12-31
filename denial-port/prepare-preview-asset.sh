#!/bin/sh
# Make the APK asset from the actual cross-built GNU/Linux binary.
set -eu
dir=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
bin=${1:?usage: prepare-preview-asset.sh /path/to/real/aarch64-unknown-linux-gnu/debug/deniald}
strip=${STRIP_ARM64:-aarch64-linux-gnu-strip}
dest="$dir/presentation/prebuilt/arm64/deniald-preview"
tmp="$dest.tmp"
trap 'rm -f "$tmp"' EXIT
"$strip" --strip-unneeded -o "$tmp" "$bin"
readelf -h "$tmp" | grep 'AArch64'
readelf -lW "$tmp" | grep '/lib/ld-linux-aarch64.so.1'
readelf -lW "$tmp" | awk '/ LOAD / {print; if ($NF!="0x10000") bad=1; n++} END{exit (!n||bad)}'
readelf -d "$tmp" | grep 'libdenialdroid_present.so'
# This source checkpoint adds the opt-in touch ABI. Refuse to pair new
# deniald with the old Dev3 output-only transport, or publish old code
# under a new preview version.
readelf --dyn-syms -W "$tmp" | grep 'UND.*dwp_enable_touch'
strings "$tmp" | grep -F "official shell keyboard service active in host-presented session"
strings "$tmp" | grep -F "this control is not supported by the Android host-presented session"
strings "$tmp" | grep -F "host keyboard resize preference loaded"
readelf -h "$(dirname "$dest")/libdenialdroid_present.so" | grep AArch64
readelf --dyn-syms -W "$(dirname "$dest")/libdenialdroid_present.so" | grep 'GLOBAL.*dwp_enable_touch'
mv "$tmp" "$dest"
sha256sum "$dest"
