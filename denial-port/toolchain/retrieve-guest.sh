#!/bin/bash
# Download and inspect official GNU/Linux AArch64 release. No host installs,
# no root, no executing guest code, no APK bundling.
set -euo pipefail
[[ $# == 1 ]] || { echo "Usage: $0 OUTPUT_DIRECTORY"; exit 2; }
T=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$1"
D=$(realpath "$1")
for c in python3 curl sha256sum gpg dpkg-deb readelf; do command -v "$c" >/dev/null; done
[[ ! -e "$D/guest" ]] || { echo "Refusing existing guest extraction; choose fresh directory"; exit 1; }
mkdir -p "$D/download"
KEYHOME=$(mktemp -d "$D/gpg.XXXXXX")
trap 'rm -rf -- "$KEYHOME"' EXIT
chmod 700 "$KEYHOME"
KEYRING="$KEYHOME/denial.gpg"
gpg --batch --homedir "$KEYHOME" --dearmor --output "$KEYRING" "$T/denial-repo-key.asc"
FPR=AE4108FA5E91E26BE0EE331E0F5B3AD16E023091
ACTUAL=$(gpg --batch --homedir "$KEYHOME" --no-default-keyring --keyring "$KEYRING" --with-colons --fingerprint | awk -F: '/^fpr:/{print $10;exit}')
[[ "$ACTUAL" == "$FPR" ]] || { echo "Unexpected upstream key fingerprint"; exit 1; }
BASE=https://github.com/denialwm/denial/releases/download/v0.7.14
while read -r expected name; do
    [[ "$name" == denial-flutter-engine_0.7.14-1_arm64.deb || "$name" == denial_0.7.14-1_arm64.deb ]] || exit 2
    path="$D/download/$name"
    if [[ ! -f "$path" ]]; then
        curl --fail --location --retry 2 --proto '=https' --tlsv1.2 --output "$path.part" "$BASE/$name"
        mv -- "$path.part" "$path"
    fi
    printf '%s  %s\n' "$expected" "$path" | sha256sum -c -
    if [[ ! -f "$path.sig" ]]; then
        curl --fail --location --retry 2 --proto '=https' --tlsv1.2 --output "$path.sig.part" "$BASE/$name.sig"
        mv -- "$path.sig.part" "$path.sig"
    fi
    gpg --batch --homedir "$KEYHOME" --no-auto-key-retrieve --no-default-keyring --keyring "$KEYRING" --status-fd 1 --verify "$path.sig" "$path" > "$path.verify.txt"
    awk -v fpr="$FPR" '$1=="[GNUPG:]" && $2=="VALIDSIG" && $NF==fpr {n++} END{exit(n!=1)}' "$path.verify.txt"
    [[ "$(dpkg-deb -f "$path" Architecture)" == arm64 && "$(dpkg-deb -f "$path" Version)" == 0.7.14-1 ]]
    echo "Verified signed v0.7.14 artifact: $name"
done < <(python3 - "$T/release-lock.json" <<'PY'
import json,sys
for a in json.load(open(sys.argv[1]))["assets"]:
    print(a["sha256"], a["file"])
PY
)
mkdir "$D/guest"
dpkg-deb -x "$D/download/denial-flutter-engine_0.7.14-1_arm64.deb" "$D/guest"
dpkg-deb -x "$D/download/denial_0.7.14-1_arm64.deb" "$D/guest"
# Known manifest inconsistency in this particular release intentionally fails:
python3 "$T/check-guest.py" "$D/guest"
