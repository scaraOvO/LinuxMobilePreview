#!/bin/sh
# Runs inside Debian PRoot, never in the Android/bionic shell.
# Download exactly the signed upstream release artifacts whose signatures
# and SHA-256 values were checked during development. Do not execute upstream
# package maintainer scripts; extract the matching official AOT bundle only.
set -eu
test "$(dpkg --print-architecture)" = arm64
base=/opt/denialdroid
dest="$base/official-0.7.14"
mkdir -p "$base"
test ! -L "$base"
verify_bundle(){
    b="$1"
    test -f "$b/lib/libapp.so"
    test -f "$b/data/flutter_assets/AssetManifest.bin"
    printf '%s  %s\n' '6dff996a8a78365c8e77270e555d80f7720e9e808d69a46f9177f72a43f6fe2e' "$b/lib/libflutter_engine.so" \
        '325a86063d26334c2eabe1743cea073b612540fbf3d8fc2ef0b5708e3763a8c7' "$b/data/icudtl.dat" \
        '0bac054a88034e6ea9869b21f567318d0e79c5df5c67a84553f4888275826437' "$b/lib/libapp.so" \
        '80fed6f4a48b5a351c3810513b9fb7ae11ce19de1f5d6a44d0f6d4957a133afa' "$b/.denial-ui-source.json" \
        '59fa94a371888001d61a95777e431ebad740479f9561f99311354648dc40f905' "$b/data/flutter_assets/AssetManifest.bin" | sha256sum -c
}
if [ "${1:-}" = --verify ]; then
    verify_bundle "$dest/bundle"
    exit 0
fi
if [ -e "$dest" ]; then
    test ! -L "$dest"
    verify_bundle "$dest/bundle"
    echo "Official Denial bundle already installed and validated."
    exit 0
fi
export DEBIAN_FRONTEND=noninteractive
# Root-mode here is PRoot's emulated UID, not Android root.
apt-get install -y --no-install-recommends curl ca-certificates libegl1 libegl-mesa0 libgl1 libgles2 libgl1-mesa-dri libgbm1 libinput10 libudev1 libseat1 libdrm2 libxcb1 libx11-6 libwayland-client0 libwayland-server0 libxkbcommon0 libvulkan1 libfontconfig1 fontconfig fonts-dejavu-core xkb-data dbus
work=$(mktemp -d "$base/.denial-0.7.14.XXXXXX")
trap 'rm -rf -- "$work"' EXIT HUP INT TERM
mkdir "$work/downloads" "$work/original"
url=https://github.com/denialwm/denial/releases/download/v0.7.14
fetch(){
    file="$1"; hash="$2"
    # Validate the checksum itself before initiating a large download.
    if [ "${#hash}" -ne 64 ]; then
        echo "Invalid pinned SHA-256 length for $file" >&2
        exit 2
    fi
    case "$hash" in *[!0123456789abcdef]*)
        echo "Invalid pinned SHA-256 characters for $file" >&2; exit 2;;
    esac
    echo "Downloading verified official artifact: $file"
    curl --fail --location --retry 2 --max-time 600 --proto '=https' --proto-redir '=https' "$url/$file" -o "$work/downloads/$file"
    printf '%s  %s\n' "$hash" "$work/downloads/$file" | sha256sum -c
}
fetch denial_0.7.14-1_arm64.deb d59c0efa6c1a758b9e551ea13bece36ad19c77a4d17031bf9fe02980ed4e4418
fetch denial-flutter-engine_0.7.14-1_arm64.deb 702e1243b20844c034a23b5f6285c4acd55f11e0a5827f8446e0516632549bbb
fetch denial-flutter-engine_0.7.14-1_amd64.deb 756aed77fa844320594995f4baf009931cd41078f3b4a9e9ceea4b85c0b74908
dpkg-deb -x "$work/downloads/denial_0.7.14-1_arm64.deb" "$work/original"
dpkg-deb -x "$work/downloads/denial-flutter-engine_0.7.14-1_arm64.deb" "$work/original"
origin="$work/original/usr/lib/denial/flutter"
printf '%s  %s\n' '319501bd0fdf9c9cb9926c0d0fd64ed95961118af700fbb4342981f088e73e8c' "$origin/data/icudtl.dat" \
    '6dff996a8a78365c8e77270e555d80f7720e9e808d69a46f9177f72a43f6fe2e' "$origin/lib/libflutter_engine.so" \
    'c9b17d39c5a3ba7cda944a05aac751870b97d6b0270742e081701209a6690771' "$work/original/usr/share/denial/flutter-engine/SOURCE_LOCK.json" | sha256sum -c
# This upstream release's ARM ICU payload mismatches its own manifest.
# The exact required architecture-neutral data is in the authenticated
# same-release amd64 package. Extract that ONE DATA FILE, not x86 code.
# Keep the original ARM bundle untouched and create a separate candidate.
dpkg-deb --fsys-tarfile "$work/downloads/denial-flutter-engine_0.7.14-1_amd64.deb" | tar -xOf - ./usr/lib/denial/flutter/data/icudtl.dat > "$work/icu.data"
printf '%s  %s\n' '325a86063d26334c2eabe1743cea073b612540fbf3d8fc2ef0b5708e3763a8c7' "$work/icu.data" | sha256sum -c
cp -a "$origin" "$work/bundle"
test ! -L "$work/bundle/data/icudtl.dat"
cp "$work/icu.data" "$work/bundle/data/icudtl.dat"
verify_bundle "$work/bundle"
# Retain signed-by-pinned-hash originals and separate candidate; no x86 engine installed.
chmod 755 "$work"
mv -T "$work" "$dest"
trap - EXIT HUP INT TERM
echo "Official Denial 0.7.14 ARM64 AOT candidate verified; actual rendering remains unverified."
