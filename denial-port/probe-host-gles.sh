#!/bin/sh
# Run actual host_gles.rs and GlApi implementation with real EGL in a small
# test-only descriptor adapter, avoiding full Denial/Flutter link. Requires
# libEGL development linker library and a real surfaceless GLES3 driver.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
checkout=$(cd "${1:?usage: probe-host-gles.sh /path/to/patched/Denial}" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$here/probe-host-gles.rs" "$work/probe.rs"
for name in topology host_output; do cp "$checkout/compositor/core/src/$name.rs" "$work/$name.rs"; done
cp "$checkout/compositor/stagecraft/src/gl_api.rs" "$work/gl_api.rs"
cp "$checkout/compositor/src/bin/deniald/flutter_runtime/renderer/host_gles.rs" "$work/host_gles.rs"
: "${RUSTC:=rustc}"
"$RUSTC" --edition=2024 "$work/probe.rs" -o "$work/probe"
LIBGL_ALWAYS_SOFTWARE=1 EGL_PLATFORM=surfaceless XDG_CACHE_HOME="$work/cache" "$work/probe"
