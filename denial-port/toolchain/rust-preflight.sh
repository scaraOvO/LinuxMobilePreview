#!/bin/bash
# Requires an existing official Rustup installation (1.98.0 and Android target).
# Does NOT install Rustup, fetch crates, or build upstream Denial.
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: $0 ANDROID_NDK_R28C OUTPUT_DIRECTORY"; exit 2; }
T=$(cd "$(dirname "$0")" && pwd)
NDK=$(realpath "$1")/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$2"; OUT=$(realpath "$2")
[[ -x "$NDK/aarch64-linux-android26-clang" ]]
rustc +1.98.0 --version | grep '^rustc 1.98.0 '
rustup target list --toolchain 1.98.0 --installed | grep -Fx aarch64-linux-android
rustc +1.98.0 --test --edition=2024 "$T/rust-smoke.rs" -o "$OUT/rust-host-smoke"
"$OUT/rust-host-smoke"
rustc +1.98.0 --crate-type=cdylib --target=aarch64-linux-android --edition=2024 -C linker="$NDK/aarch64-linux-android26-clang" -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,defs "$T/rust-smoke.rs" -o "$OUT/librust_smoke.so"
readelf -h "$OUT/librust_smoke.so" | grep AArch64
readelf -lW "$OUT/librust_smoke.so" | awk '/LOAD /{print;if($NF!="0x4000")bad=1;seen=1}END{exit(!seen||bad)}'
readelf -d "$OUT/librust_smoke.so" | grep NEEDED
if readelf --version-info "$OUT/librust_smoke.so" | grep -q GLIBC_; then echo "Wrong GNU/Linux ABI"; exit 1; fi
readelf --dyn-syms -W "$OUT/librust_smoke.so" | grep denialdroid_rust_toolchain_smoke
echo "PASS: Rust native Android ARM64 link only, not genuine Denial."
