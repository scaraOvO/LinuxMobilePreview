#!/bin/sh
# Real Denial core tests (after applying patches 1 & 2); no GPU/engine needed.
set -eu
checkout=${1:?usage: test-host-output.sh /path/to/patched/Denial}
cd "$checkout/compositor"
: "${CARGO:=cargo}"
"$CARGO" +1.98.0 test --locked -p denial-core --no-default-features host_output::tests -- --nocapture
