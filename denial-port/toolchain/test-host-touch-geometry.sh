#!/bin/sh
# Run the actual dependency-free helper used by deniald's host touch router.
set -eu
source=${1:?usage: test-host-touch-geometry.sh /path/to/patched/Denial}
file=$(realpath "$source/compositor/src/bin/deniald/wayland_frontend/input/host_touch_geometry.rs")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# The module's filename was selected from the checked-out patch; quoting the
# path as a Rust literal handles spaces without building a copied helper.
python3 - "$file" "$tmp/test.rs" <<'PY'
import json, sys
with open(sys.argv[2], "w") as out:
    out.write('#[path = ' + json.dumps(sys.argv[1]) + ']\nmod actual_host_touch_geometry;\n')
PY
"${RUSTC:-rustc}" --edition=2024 --test "$tmp/test.rs" -o "$tmp/test"
"$tmp/test"
