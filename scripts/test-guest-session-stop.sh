#!/bin/bash
set -euo pipefail
p=$(cd "$(dirname "$0")/.." && pwd); tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
marker="$tmp/stop"
sh "$p/app/src/main/assets/guest-session-runner.sh" "$marker" sh -c 'trap "" TERM; echo $$ > "$1"; while :; do sleep .1; done' sh "$tmp/pid" & runner=$!
for i in $(seq 1 30); do test -s "$tmp/pid" && break; sleep .1; done
test -s "$tmp/pid"
pid=$(cat "$tmp/pid");kill -0 "$pid"
touch "$marker"
for i in $(seq 1 80);do if ! kill -0 "$runner" 2>/dev/null;then break;fi;sleep .1;done
if kill -0 "$runner" 2>/dev/null;then echo "runner did not stop";kill "$runner" || true;exit 1;fi
wait "$runner" || true
if kill -0 "$pid" 2>/dev/null;then echo "child still running";exit 1;fi
set +e
sh "$p/app/src/main/assets/guest-session-runner.sh" "$marker" touch "$tmp/unwanted"
rc=$?
set -e
test "$rc" = 130 && test ! -e "$tmp/unwanted"
echo "PASS: private stop signal terminates actual stubborn child, no unwanted startup"
