#!/bin/sh
# Only invoked by the explicit user action in Controls; fake root inside Debian.
set -eu
test "$(dpkg --print-architecture)" = arm64
origin=/opt/denialdroid/official-0.7.14/original
binary=usr/lib/denial-apps/settings
desktop=usr/share/applications/org.denialwm.Settings.desktop
icon=usr/share/icons/hicolor/512x512/apps/org.denialwm.Settings.png
# Verify the official Settings artifacts extracted from the signed pinned deb.
printf '%s  %s\n' \
    c4d937389b7b171bae6f1514ca75403a5d3f10486904c02a90bc4d35022cb4d7 "$origin/$binary" \
    e22bccb34ba723ac649a98506cc55a776e5d751b1ec422b508dce4ced955ed6e "$origin/$desktop" \
    6bee108d06ecba9d4777bdab054ee56246736ceea9b999220bbfa70180833d50 "$origin/$icon" | sha256sum -c
# Refuse to overwrite a different user-provided version or symlink destination.
stage(){
    local rel="$1" mode="$2" target="/$1"
    if [ -e "$target" ] || [ -L "$target" ]; then
        cmp -s "$origin/$rel" "$target" || { echo "Existing file differs: $target; not overwritten" >&2; exit 2; }
        return
    fi
    install -D -m "$mode" "$origin/$rel" "$target"
}
stage "$binary" 755
stage "$desktop" 644
stage "$icon" 644
if [ -e /usr/bin/denial-settings ] || [ -L /usr/bin/denial-settings ]; then
    test /usr/bin/denial-settings -ef "/$binary" || { echo "Existing denial-settings not overwritten" >&2; exit 2; }
else
    ln -s ../lib/denial-apps/settings /usr/bin/denial-settings
fi
export DEBIAN_FRONTEND=noninteractive
apt-get install -y --no-install-recommends kitty mesa-vulkan-drivers libwayland-cursor0 libwayland-egl1 libxkbcommon0 dbus python3-minimal
test -x /usr/bin/kitty && test -x /usr/bin/denial-settings
echo "Official Settings and Debian Kitty installed. Actual window rendering and device compatibility remain to be tested."
