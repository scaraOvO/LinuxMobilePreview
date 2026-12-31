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
for patch in "$here"/0001-*.patch "$here"/0002-*.patch "$here"/0003-*.patch "$here"/0004-*.patch "$here"/0005-*.patch "$here"/0006-*.patch "$here"/0007-*.patch "$here"/0008-*.patch "$here"/0009-*.patch "$here"/0010-*.patch "$here"/0011-*.patch "$here"/0012-*.patch "$here"/0013-*.patch "$here"/0014-*.patch "$here"/0015-*.patch "$here"/0016-*.patch "$here"/0017-*.patch "$here"/0018-*.patch; do
    git -C "$work/denial" apply --check --whitespace=error-all "$patch"
    git -C "$work/denial" apply "$patch"
    echo "Applied: $(basename "$patch")"
done
git -C "$work/denial" diff --check
