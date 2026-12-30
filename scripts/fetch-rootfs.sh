#!/bin/sh
set -eu
dest="${1:-debian13-arm64.tar.gz}"
url='https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/c6456e3451089a15330de6fa33c75d47fa1ef247/trixie/slim/oci/blobs/rootfs.tar.gz'
sha='9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed'
curl --fail --location --proto '=https' --retry 2 "$url" -o "$dest.part"
printf '%s  %s\n' "$sha" "$dest.part" | sha256sum -c -
test "$(wc -c <"$dest.part")" -eq 30284291
mv "$dest.part" "$dest"
