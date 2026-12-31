#!/bin/sh
# Real D-Bus daemons are confined to a private guest runtime directory.
# No Android services are impersonated; no anonymous auth is enabled.
set -eu
: "${XDG_RUNTIME_DIR:?private runtime directory required}"
test "$XDG_RUNTIME_DIR" = /run/user/1000
dir=$(mktemp -d "$XDG_RUNTIME_DIR/dd-bus.XXXXXX")
chmod 700 "$dir"
system_pid= session_pid=
cleanup(){
  for pid in "$system_pid" "$session_pid"; do
    if [ -n "$pid" ]; then kill "$pid" 2>/dev/null || :; wait "$pid" 2>/dev/null || :; fi
  done
  rm -f "$dir/system" "$dir/session"
  if [ -d "$dir/xdg/denial" ]; then
    rm -f "$dir/xdg/denial/settings.json"
    rmdir "$dir/xdg/denial" 2>/dev/null || :
  fi
  rmdir "$dir/xdg" 2>/dev/null || :
  rmdir "$dir" 2>/dev/null || :
}
trap cleanup EXIT
trap 'exit 143' TERM
trap 'exit 130' INT
wait_socket(){
  socket=$1; child=$2; i=0
  while [ "$i" -lt 20 ] && [ ! -S "$socket" ] && kill -0 "$child" 2>/dev/null; do
    sleep .1
    i=$((i+1))
  done
  test -S "$socket"
}
# The official SettingsManager supports applicationEnvironment defaults.
# Use a temporary highest-priority XDG system config; user files retain precedence.
if [ "${DENIALDROID_CLIENT_SOFTWARE:-0}" = 1 ] || [ "${DENIALDROID_CLIENT_WSI:-0}" = 1 ]; then
  mode=software
  if [ "${DENIALDROID_CLIENT_WSI:-0}" = 1 ]; then mode=gpu-wsi; fi
  mkdir -m 700 "$dir/xdg"
  if /usr/bin/python3 /run/denialdroid/guest-app-render-policy.py "$dir/xdg" "$mode"; then
    export XDG_CONFIG_DIRS="$dir/xdg:${XDG_CONFIG_DIRS:-/etc/xdg}"
  else
    echo "Guest application compatibility policy could not be generated; refusing mixed mode" >&2
    exit 78
  fi
fi
if ! command -v dbus-daemon >/dev/null; then
  echo "Guest D-Bus unavailable; continue without it."
  set +e
  /bin/sh /run/denialdroid/guest-session-runner.sh "$XDG_RUNTIME_DIR/.linuxmobile-stop" "$@"
  exit "$?"
fi
# Real Debian system-bus policy; privilege transition may fail under PRoot.
dbus-daemon --system --nofork --nopidfile --address="unix:path=$dir/system" &
system_pid=$!
if wait_socket "$dir/system" "$system_pid"; then
  export DBUS_SYSTEM_BUS_ADDRESS="unix:path=$dir/system"
  if timeout 3 dbus-send --system --print-reply --dest=org.freedesktop.DBus /org/freedesktop/DBus org.freedesktop.DBus.ListNames >/dev/null 2>&1; then
    echo "Guest system D-Bus: verified real ListNames reply (services may be absent)"
  else echo "Guest system D-Bus: socket created; real reply not verified"; fi
else echo "Guest system D-Bus failed to start; native services not emulated"; fi
dbus-daemon --session --nofork --nopidfile --address="unix:path=$dir/session" &
session_pid=$!
if wait_socket "$dir/session" "$session_pid"; then
  export DBUS_SESSION_BUS_ADDRESS="unix:path=$dir/session"
  if timeout 3 dbus-send --session --print-reply --dest=org.freedesktop.DBus /org/freedesktop/DBus org.freedesktop.DBus.ListNames >/dev/null 2>&1; then
    echo "Guest session D-Bus: verified real ListNames reply"
  else echo "Guest session D-Bus: socket created; real reply not verified"; fi
else echo "Guest session D-Bus failed to start; continuing without bus"; fi
# Keep daemon lifetime scoped to the actual client. Failure preserves baseline.
set +e
/bin/sh /run/denialdroid/guest-session-runner.sh "$XDG_RUNTIME_DIR/.linuxmobile-stop" "$@"
rc=$?
exit "$rc"
