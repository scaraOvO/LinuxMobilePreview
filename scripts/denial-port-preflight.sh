#!/bin/sh
# Stage 0 preflight, not a claim that the official compositor builds for Android.
set -eu
checkout="${1:?usage: denial-port-preflight.sh /path/to/denial}"
test -f "$checkout/compositor/Cargo.toml"
test -f "$checkout/prebuilt/flutter-engine/SOURCE_LOCK.json"
printf '%s\n' 'Denial commit:'
git -C "$checkout" rev-parse HEAD
printf '%s\n' 'Selected pinned Rust toolchain:'
cat "$checkout/rust-toolchain.toml"
printf '%s\n' 'Flutter engine lock:'
cat "$checkout/prebuilt/flutter-engine/SOURCE_LOCK.json"
printf '%s\n' 'KMS/Flutter feature dependency:'
grep -nE '^(default|flutter|kms)[[:space:]]*=' "$checkout/compositor/Cargo.toml"
printf '%s\n' 'NDK cross-target to use after KMS backend refactor: aarch64-linux-android'
if command -v rustup >/dev/null; then rustup target list --installed; else echo 'Rust toolchain not installed'; fi
echo 'Upstream is still KMS-coupled. The actual Android Denial cross-build belongs to phase 3; no fake build attempted.'
