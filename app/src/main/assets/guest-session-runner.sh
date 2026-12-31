#!/bin/sh
# Supervise only this session's compositor. The marker lives in its private
# Android-created XDG_RUNTIME_DIR. PRoot --kill-on-exit reaps traced descendants.
set -eu
marker=$1
shift
test "$#" -gt 0
if [ -e "$marker" ]; then exit 130; fi
client= watcher=
terminate_client(){
    if [ -n "$client" ] && kill -0 "$client" 2>/dev/null; then
        kill -TERM "$client" 2>/dev/null || :
        n=0
        while kill -0 "$client" 2>/dev/null && [ "$n" -lt 8 ]; do
            sleep .25; n=$((n+1))
        done
        if kill -0 "$client" 2>/dev/null; then kill -KILL "$client" 2>/dev/null || :; fi
    fi
}
cleanup(){
    if [ -n "$watcher" ]; then kill "$watcher" 2>/dev/null || :; wait "$watcher" 2>/dev/null || :; fi
    terminate_client
}
trap cleanup EXIT
trap 'exit 143' TERM
trap 'exit 130' INT
"$@" &
client=$!
(
    while kill -0 "$client" 2>/dev/null; do
        if [ -e "$marker" ]; then terminate_client; exit 0; fi
        sleep .25
    done
)&
watcher=$!
set +e
wait "$client"
rc=$?
client=
exit "$rc"
