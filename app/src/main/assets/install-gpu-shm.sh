#!/bin/sh
# Isolated experimental driver: never overwrite the proven Dec 31 GPU bundle.
set -eu
base=/opt/denialdroid
dest="$base/mesa-gpu-shm1"
archive=/run/denialdroid/mesa-gpu-shm1.tar.gz
cd /run/denialdroid
sha256sum -c mesa-gpu-shm1.tar.gz.sha256
if [ -e "$dest" ] || [ -L "$dest" ]; then
  test -d "$dest" && test ! -L "$dest" && test -f "$dest/FILES.sha256" || { echo "Unknown GPU SHM driver directory; refusing overwrite";exit 1; }
  if tar -xOf "$archive" ./FILES.sha256 | cmp -s - "$dest/FILES.sha256" && (cd "$dest";sha256sum -c FILES.sha256 >/dev/null && find . -type l -printf '%P %l\n'|LC_ALL=C sort|cmp -s - SYMLINKS.txt);then
    echo "Guest Wayland GPU SHM patched driver verified in existing prefix";exit 0
  fi
  echo "GPU SHM driver hash mismatch; refusing overwrite";exit 1
fi
mkdir -p "$base"
tmp=$(mktemp -d "$base/.mesa-turnip-wsi.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
tar --no-same-owner --no-same-permissions -xzf "$archive" -C "$tmp"
(cd "$tmp";sha256sum -c FILES.sha256 && find . -type l -printf '%P %l\n'|LC_ALL=C sort|cmp -s - SYMLINKS.txt)
test -f "$tmp/share/vulkan/icd.d/freedreno_icd.armv8.json"
test -f "$tmp/lib/libvulkan_freedreno.so"
test -f "$tmp/lib/libgallium-26.1.0.so"
test -e "$tmp/lib/libEGL.so.1"
mv -T "$tmp" "$dest";trap - EXIT
echo "Guest Wayland GPU SHM patched ARM64 driver installed; hardware window not yet verified"
