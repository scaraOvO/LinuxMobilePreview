#!/bin/bash
set -euo pipefail
P=$(cd "$(dirname "$0")/.." && pwd);tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/provision" "$tmp/opt/mesa-kgsl-26.1.0"
printf 'old driver untouched\n' > "$tmp/opt/mesa-kgsl-26.1.0/sentinel"
cp "$P/app/src/main/assets"/mesa-turnip-wsi1.tar.gz* "$tmp/provision/"
sed -e "s#/run/denialdroid#$tmp/provision#g" -e "s#base=/opt/denialdroid#base=$tmp/opt#g" "$P/app/src/main/assets/install-turnip-wsi.sh" > "$tmp/install.sh"
sh "$tmp/install.sh"
sh "$tmp/install.sh"
root="$tmp/opt/mesa-turnip-wsi1"
readelf -h "$root/lib/libvulkan_freedreno.so"|grep AArch64
grep -F 'DenialDroid WSI selected uncached coherent' "$root/wsi-patch.txt"
printf 'x' >> "$root/lib/libvulkan_freedreno.so"
if sh "$tmp/install.sh";then echo "tampering accepted" >&2;exit 1;fi
grep -Fx 'old driver untouched' "$tmp/opt/mesa-kgsl-26.1.0/sentinel"
echo "PASS: actual patched driver archive, idempotent install, tamper rejection, known-good driver untouched"
