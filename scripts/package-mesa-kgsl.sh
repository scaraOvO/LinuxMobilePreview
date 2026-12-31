#!/usr/bin/env bash
# Package only real compiled runtime, keep symlinks and exact archive hashes.
set -euo pipefail
[[ $# == 3 ]] || { echo "Usage: $0 INSTALLED_PREFIX ASSETS_DIR STRIP_ARM64" >&2; exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
prefix=$(realpath "$1"); assets=$(realpath "$2"); strip="$3"
test -f "$prefix/lib/libvulkan_freedreno.so"; test -e "$prefix/lib/libEGL.so.1"; test -e "$prefix/lib/libgallium-26.1.0.so"
test -f "$prefix/share/vulkan/icd.d/freedreno_icd.armv8.json"
dest=$(mktemp -d);trap 'rm -rf "$dest"' EXIT
cp -a "$prefix/lib" "$prefix/share" "$dest/"
rm -rf "$dest/lib/pkgconfig"
mkdir -p "$dest/licenses"; cp -a "$P/third_party/mesa-26.1.0/." "$dest/licenses/"
while IFS= read -r -d '' f; do
  readelf -h "$f"|grep -q AArch64
  "$strip" --strip-unneeded "$f"
done < <(find "$dest/lib" -type f -name '*.so*' -print0)
# Ensure actual KGSL path is in the exact compiled Vulkan binary.
strings "$dest/lib/libvulkan_freedreno.so" | grep -F '/dev/kgsl-3d0' > "$dest/kgsl-device-path.txt"
(cd "$dest"; find . -type l -printf '%P %l\n' | LC_ALL=C sort > SYMLINKS.txt; find . -type f ! -name FILES.sha256 -print0 | sort -z | xargs -0 sha256sum > FILES.sha256)
tar --sort=name --owner=0 --group=0 --numeric-owner -czf "$assets/mesa-kgsl-26.1.0.tar.gz" -C "$dest" .
(cd "$assets"; sha256sum mesa-kgsl-26.1.0.tar.gz > mesa-kgsl-26.1.0.tar.gz.sha256)
