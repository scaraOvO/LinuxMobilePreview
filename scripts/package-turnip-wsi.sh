#!/usr/bin/env bash
set -euo pipefail
[[ $# == 3 ]] || { echo "Usage: $0 INSTALLED_PREFIX ASSETS_DIR STRIP_ARM64" >&2;exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
prefix=$(realpath "$1");assets=$(realpath "$2");strip=$3
test -f "$prefix/lib/libvulkan_freedreno.so"
test -f "$prefix/share/vulkan/icd.d/freedreno_icd.armv8.json"
dest=$(mktemp -d);trap 'rm -rf "$dest"' EXIT
mkdir -p "$dest/lib" "$dest/share/vulkan/icd.d" "$dest/licenses"
cp "$prefix/lib/libvulkan_freedreno.so" "$dest/lib/"
cp "$prefix/share/vulkan/icd.d/freedreno_icd.armv8.json" "$dest/share/vulkan/icd.d/"
if [ -d "$prefix/share/drirc.d" ];then cp -a "$prefix/share/drirc.d" "$dest/share/";fi
cp -a "$P/third_party/mesa-26.1.0/." "$dest/licenses/"
readelf -h "$dest/lib/libvulkan_freedreno.so"|grep AArch64
"$strip" --strip-unneeded "$dest/lib/libvulkan_freedreno.so"
strings "$dest/lib/libvulkan_freedreno.so" | grep -F 'DenialDroid WSI selected uncached coherent' > "$dest/wsi-patch.txt"
grep -q '/opt/denialdroid/mesa-turnip-wsi1/lib/libvulkan_freedreno.so' "$dest/share/vulkan/icd.d/freedreno_icd.armv8.json"
(cd "$dest"; find . -type l -printf '%P %l\n'|LC_ALL=C sort > SYMLINKS.txt;find . -type f ! -name FILES.sha256 -print0|sort -z|xargs -0 sha256sum > FILES.sha256)
tar --sort=name --owner=0 --group=0 --numeric-owner -czf "$assets/mesa-turnip-wsi1.tar.gz" -C "$dest" .
(cd "$assets";sha256sum mesa-turnip-wsi1.tar.gz > mesa-turnip-wsi1.tar.gz.sha256)
