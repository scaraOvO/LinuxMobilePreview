#!/bin/sh
# Apply all patches to a throwaway clone; leave the source checkout untouched.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
checkout=${1:?usage: verify-series.sh /path/to/clean/Denial}
base=66938f648fd7c24134a5d5785a2374ff64d99d9f
test "$(git -C "$checkout" rev-parse HEAD)" = "$base"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git clone --quiet --shared --no-checkout "$checkout" "$work/denial"
git -C "$work/denial" checkout --quiet "$base"
for patch in "$here"/0001-*.patch "$here"/0002-*.patch "$here"/0003-*.patch "$here"/0004-*.patch; do
    git -C "$work/denial" apply --check --whitespace=error-all "$patch"
    git -C "$work/denial" apply "$patch"
    echo "Applied: $(basename "$patch")"
done
git -C "$work/denial" diff --check
