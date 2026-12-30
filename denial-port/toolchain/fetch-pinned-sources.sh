#!/bin/bash
# Opt-in source retrieval only. No gclient sync, gn, compiler or engine build.
set -euo pipefail
[[ $# == 1 ]] || { echo "Usage: $0 NEW_SOURCE_DIRECTORY"; exit 2; }
T=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$1"; D=$(realpath "$1")
clone_pin() {
    local name=$1 url=$2 sha=$3 folder="$D/$1"
    [[ ! -e "$folder" ]] || { echo "Refusing existing path $folder"; exit 1; }
    git init -q "$folder"
    git -C "$folder" remote add origin "$url"
    git -C "$folder" fetch --depth=1 --filter=blob:none origin "$sha"
    git -C "$folder" checkout --detach "$sha"
    [[ "$(git -C "$folder" rev-parse HEAD)" == "$sha" ]]
    [[ -z "$(git -C "$folder" status --porcelain)" ]]
    printf '%s %s\n' "$name" "$sha"
}
clone_pin denial https://github.com/denialwm/denial.git 66938f648fd7c24134a5d5785a2374ff64d99d9f
cmp "$T/SOURCE_LOCK.json" "$D/denial/prebuilt/flutter-engine/SOURCE_LOCK.json"
cmp "$T/flutter-engine-abi.json" "$D/denial/packaging/flutter-engine-abi.json"
while read -r name url sha; do
    clone_pin "$name" "$url" "$sha"
done < <(python3 - "$T/SOURCE_LOCK.json" <<'PY'
import json,sys
x=json.load(open(sys.argv[1]))
for name in ["flutter","skia","depot_tools"]:
    print(name,x[name]["repository"],x[name]["revision"])
PY
)
echo "Pinned source checkouts only; full gclient/CIPD/dependencies, target GN graph and port remain unbuilt."
echo "b835fd3140b07bbe275489dbcbaa2bc9d4442c69cc407f0fd6bcfadc18225b0e  $D/flutter/engine/src/flutter/shell/platform/embedder/embedder.h" | sha256sum -c -
echo "8449e81a53e91ac337f11ba5932a15be0bda4006acd57f4984582b252d75a379  $D/denial/compositor/flutter-engine/src/sys.rs" | sha256sum -c -
