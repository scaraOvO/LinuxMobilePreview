#!/usr/bin/env bash
# Real driver archive install, idempotency and tampered symlink refusal fixture.
# Does not load an ARM driver on x86 or claim Android GPU validation.
set -euo pipefail
P=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/provision" "$tmp/opt"
cp "$P/app/src/main/assets"/mesa-kgsl-26.1.0.tar.gz* "$tmp/provision/"
sed -e "s#/run/denialdroid#$tmp/provision#g" -e "s#base=/opt/denialdroid#base=$tmp/opt#g" "$P/app/src/main/assets/install-guest-gpu.sh" > "$tmp/install.sh"
sh "$tmp/install.sh"
sh "$tmp/install.sh"
root="$tmp/opt/mesa-kgsl-26.1.0"
readelf -h "$root/lib/libvulkan_freedreno.so" | grep AArch64
readelf -Ws "$root/lib/libvulkan_freedreno.so" | grep -E 'vk_icd(GetInstanceProcAddr|NegotiateLoaderICDInterfaceVersion)'
grep -F '/dev/kgsl-3d0' "$root/kgsl-device-path.txt"
ln -sfn libGLESv2.so.2 "$root/lib/libEGL.so.1"
if sh "$tmp/install.sh"; then echo "tampered symlink was accepted" >&2; exit 1; fi
echo "PASS: archive installation, verified reuse, refusal of tampered symlink"
