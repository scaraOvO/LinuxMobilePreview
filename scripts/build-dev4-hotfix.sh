#!/bin/bash
# Deterministic native hotfix assembled from the known Dev3 host code, real rebuilt
# ARM64 GNU assets and a fresh AAPT2 resource build with stable IDs.
# This is not a fresh Kotlin/Gradle compile. It intentionally preserves Dev3's UI.
set -euo pipefail
[[ $# == 3 ]] || { echo "usage: $0 DEV3_APK ANDROID_SDK_DIR OUTPUT_UNSIGNED_ALIGNED_APK" >&2; exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
old=$(realpath "$1"); sdk=$(realpath "$2"); output=$(realpath -m "$3")
a="$sdk/build-tools/35.0.0"
[[ "$(sha256sum "$old" | awk '{print $1}')" == 49434010988ea46020df8851bc6e853bbc11a09719b7d9bb47ecf8bf2f3d6829 ]]
[[ "$(sha256sum "$P/denial-port/presentation/prebuilt/arm64/deniald-preview" | awk '{print $1}')" == 8bcdf9b55a16a54c06d619bf6119ccc5b9a762e4e07a2f55f3990b4c49884e64 ]] || { echo "This historical hotfix requires the Dev4 source archive and exact Dev4 native guest; do not package Dev5 as Dev4." >&2; exit 2; }
python3 "$P/denial-port/toolchain/test-install-pins.py"
h=$(mktemp -d); trap 'rm -rf "$h"' EXIT
"$a/aapt2" compile --dir "$P/app/src/main/res" -o "$h/app-res.zip"
"$a/aapt2" compile --dir "$P/third_party/terminal-view/src/main/res" -o "$h/term-res.zip"
cat > "$h/stable-ids.txt" <<'EOF'
org.linuxmobile.preview:drawable/text_select_handle_left_material = 0x7f010000
org.linuxmobile.preview:drawable/text_select_handle_right_material = 0x7f010001
org.linuxmobile.preview:string/copy_text = 0x7f020000
org.linuxmobile.preview:string/paste_text = 0x7f020001
org.linuxmobile.preview:string/text_selection_more = 0x7f020002
org.linuxmobile.preview:style/AppTheme = 0x7f030000
EOF
sed 's#<manifest xmlns:#<manifest package="org.denialdroid.app" xmlns:#' "$P/app/src/main/AndroidManifest.xml" > "$h/AndroidManifest.xml"
"$a/aapt2" link -I "$sdk/platforms/android-35/android.jar" --manifest "$h/AndroidManifest.xml" --stable-ids "$h/stable-ids.txt" --rename-manifest-package org.linuxmobile.preview --rename-resources-package org.linuxmobile.preview --min-sdk-version 24 --target-sdk-version 28 --version-code 9 --version-name 0.3.0-dev4-hotfix -o "$h/resources.apk" "$h/app-res.zip" "$h/term-res.zip"
diff <("$a/aapt2" dump resources "$old" | grep 'resource 0x') <("$a/aapt2" dump resources "$h/resources.apk" | grep 'resource 0x')
python3 - "$P" "$old" "$h" <<'PY'
import zipfile, pathlib, sys
p,old,h=map(pathlib.Path,sys.argv[1:])
replace={
'assets/deniald-preview':p/'denial-port/presentation/prebuilt/arm64/deniald-preview',
'assets/libdenialdroid_present.so':p/'denial-port/presentation/prebuilt/arm64/libdenialdroid_present.so',
'assets/install-denial-preview.sh':p/'app/src/main/assets/install-denial-preview.sh',
}
with zipfile.ZipFile(old) as prior,zipfile.ZipFile(h/'resources.apk') as resources,zipfile.ZipFile(h/'unsigned.apk','w') as out:
    for entry in prior.infolist():
        name=entry.filename
        if name in ('AndroidManifest.xml','resources.arsc','META-INF/version-control-info.textproto') or name.startswith('res/') or (name.startswith('META-INF/') and name.upper().endswith(('.MF','.SF','.RSA','.DSA','.EC'))): continue
        out.writestr(entry,replace[name].read_bytes() if name in replace else prior.read(entry))
    for entry in resources.infolist(): out.writestr(entry,resources.read(entry))
with zipfile.ZipFile(h/'unsigned.apk') as z,zipfile.ZipFile(old) as prior:
    assert z.testzip() is None
    assert z.read('classes.dex')==prior.read('classes.dex')
    assert all(z.read(i.filename)==prior.read(i.filename) for i in prior.infolist() if i.filename.startswith('lib/'))
    for name,path in replace.items(): assert z.read(name)==path.read_bytes()
PY
mkdir -p "$(dirname "$output")"
"$a/zipalign" -P 16 -f 4 "$h/unsigned.apk" "$output"
"$a/zipalign" -c -P 16 4 "$output"
echo "Unsigned native hotfix: $output; sign with the private preview signing key."
