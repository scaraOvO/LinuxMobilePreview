#!/bin/bash
# Explicit opt-in: obtain same-version signed amd64 package and construct
# an independent ICU-only candidate guest. Never modifies original.
set -euo pipefail
[[ $# == 3 ]] || { echo "Usage: $0 ORIGINAL_ARM_EXTRACTION NEW_CANDIDATE_DIR DOWNLOAD_DIR"; exit 2; }
T=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$3"; D=$(realpath "$3")
name=denial-flutter-engine_0.7.14-1_amd64.deb
base=https://github.com/denialwm/denial/releases/download/v0.7.14
for item in "$name" "$name.sig"; do
    if [[ ! -f "$D/$item" ]]; then
        curl --fail --location --retry 2 --proto '=https' --tlsv1.2 -o "$D/$item.part" "$base/$item"
        mv -- "$D/$item.part" "$D/$item"
    fi
done
python3 "$T/prepare-icu-candidate.py" "$1" "$2" "$D/$name"
