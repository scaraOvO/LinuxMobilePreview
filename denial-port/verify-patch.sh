#!/bin/sh
# Validate against the pinned clean upstream checkout without mutating it.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
checkout=${1:?usage: verify-patch.sh /path/to/clean/Denial}
base=66938f648fd7c24134a5d5785a2374ff64d99d9f
test "$(git -C "$checkout" rev-parse HEAD)" = "$base"
git -C "$checkout" diff --quiet HEAD -- compositor
git -C "$checkout" apply --check --whitespace=error-all "$here/0001-frontend-host-presented-platform.patch"
echo "Patch applies to $base"
