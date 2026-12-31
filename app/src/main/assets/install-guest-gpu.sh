#!/bin/sh
# Install only our authenticated, compiled ARM64 GNU/Linux GPU bundle.
set -eu
base=/opt/denialdroid
dest="$base/mesa-kgsl-26.1.0"
cd /run/denialdroid
sha256sum -c mesa-kgsl-26.1.0.tar.gz.sha256
if [ -e "$dest" ] || [ -L "$dest" ]; then
  test -d "$dest" && test ! -L "$dest" && test -f "$dest/FILES.sha256" || {
    echo "Guest GPU directory already exists; refusing to overwrite unknown files"; exit 1;
  }
  if tar -xOf /run/denialdroid/mesa-kgsl-26.1.0.tar.gz ./FILES.sha256 | cmp -s - "$dest/FILES.sha256" && (cd "$dest"; sha256sum -c FILES.sha256 >/dev/null && find . -type l -printf '%P %l\n' | LC_ALL=C sort | cmp -s - SYMLINKS.txt); then
    echo "Guest GPU bundle verified in existing private prefix"
    exit 0
  fi
  echo "Guest GPU directory hash mismatch; refusing to overwrite existing files";exit 1
fi
mkdir -p "$base"
tmp=$(mktemp -d "$base/.mesa-kgsl.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
tar --no-same-owner --no-same-permissions -xzf /run/denialdroid/mesa-kgsl-26.1.0.tar.gz -C "$tmp"
(cd "$tmp"; sha256sum -c FILES.sha256 && find . -type l -printf '%P %l\n' | LC_ALL=C sort | cmp -s - SYMLINKS.txt)
test -f "$tmp/share/vulkan/icd.d/freedreno_icd.armv8.json"
test -e "$tmp/lib/libvulkan_freedreno.so"
test -e "$tmp/lib/libEGL.so.1"
test -e "$tmp/lib/libgallium-26.1.0.so"
mv -T "$tmp" "$dest"
trap - EXIT
echo "Guest GPU: ARM64 GNU Mesa 26.1.0 Turnip/KGSL + Zink installed; not yet hardware verified"
