#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
RUSTC=${RUSTC:?set RUSTC to official Rust 1.98 rustc with aarch64-unknown-linux-gnu std}
CC=${CC:?set CC to Debian ARM64 GNU cross compiler/wrapper}
out="$here/prebuilt/arm64"
test -f "$out/libdenialdroid_present.so"
mkdir -p "$out"
temp=$(mktemp -d);trap 'rm -rf "$temp"' EXIT
"$RUSTC" --edition=2024 --target aarch64-unknown-linux-gnu --crate-name denial_host_presentation --crate-type rlib \
 "$here/rust/src/lib.rs" -L native="$out" -l dylib=denialdroid_present -o "$temp/libdenial_host_presentation.rlib"
"$RUSTC" --edition=2024 --target aarch64-unknown-linux-gnu -C linker="$CC" -C opt-level=s -C strip=symbols \
 -C 'link-arg=-Wl,-rpath,$ORIGIN' -C link-arg=-Wl,-z,max-page-size=65536 \
 "$here/rust/guest_smoke.rs" --extern denial_host_presentation="$temp/libdenial_host_presentation.rlib" \
 -L native="$out" -o "$out/denial-present-smoke"
readelf -h "$out/denial-present-smoke"|grep AArch64
readelf -lW "$out/denial-present-smoke"|grep -E 'interpreter| LOAD '
readelf -d "$out/denial-present-smoke"|grep -E 'NEEDED|RUNPATH'
