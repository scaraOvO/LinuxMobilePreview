#!/bin/sh
# Compile the exact upstream-patched source policy, no Smithay or hardware.
set -eu
checkout=${1:?usage: test-policy.sh /path/to/patched/Denial}
checkout=$(cd "$checkout" && pwd)
: "${RUSTC:=rustc}"
module="$checkout/compositor/src/bin/deniald/wayland_frontend/platform_policy.rs"
test -f "$module"
# Reject another revision instead of silently testing unrelated code.
base=66938f648fd7c24134a5d5785a2374ff64d99d9f
git -C "$checkout" merge-base --is-ancestor "$base" HEAD
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$module" "$work/platform_policy.rs"
printf '#[path = "platform_policy.rs"]\nmod platform_policy;\n' > "$work/harness.rs"
"$RUSTC" --version
"$RUSTC" --edition=2024 --test "$work/harness.rs" -o "$work/policy"
"$work/policy"
