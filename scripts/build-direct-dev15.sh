#!/usr/bin/env bash
# Fresh direct AAPT2/Javac/Kotlin/D8 + NDK build for Dev15 when Gradle dependency
# resolution is unavailable. No DEX is copied from prior APKs. Unsigned output.
set -euo pipefail
[[ $# == 4 ]] || { echo "usage: $0 ANDROID_SDK NDK JARS OUTPUT_APK"; exit 2; }
P=$(cd "$(dirname "$0")/.." && pwd)
SDK=$(realpath "$1"); NDK=$(realpath "$2"); J=$(realpath "$3"); OUT=$(realpath -m "$4")
A="$SDK/build-tools/35.0.0"; ANDROID="$SDK/platforms/android-35/android.jar"
N="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
H=$(mktemp -d); trap 'rm -rf "$H"' EXIT
mkdir -p "$H/gen" "$H/classes" "$H/kclasses" "$H/tests" "$H/dex"
python3 "$P/denial-port/toolchain/test-install-pins.py"
"$P/graphics/build-android.sh" "$NDK"
"$A/aapt2" compile --dir "$P/app/src/main/res" -o "$H/app-res.zip"
"$A/aapt2" compile --dir "$P/third_party/terminal-view/src/main/res" -o "$H/term-res.zip"
sed 's#<manifest xmlns:#<manifest package="org.denialdroid.app" xmlns:#' "$P/app/src/main/AndroidManifest.xml" > "$H/AndroidManifest.xml"
"$A/aapt2" link -I "$ANDROID" --manifest "$H/AndroidManifest.xml" --java "$H/gen" --extra-packages com.termux.view:com.termux.emulator --rename-manifest-package org.linuxmobile.preview --rename-resources-package org.linuxmobile.preview --min-sdk-version 31 --target-sdk-version 28 --version-code 20 --version-name 0.3.0-dev15 -o "$H/resources.apk" "$H/app-res.zip" "$H/term-res.zip"
"$N/aarch64-linux-android26-clang" -Os -fPIC -fstack-protector-strong -shared "$P/third_party/terminal-emulator/src/main/jni/termux.c" -Wl,-z,defs -Wl,-z,max-page-size=16384 -o "$H/libtermux.so"
find "$P/third_party/terminal-emulator/src/main/java" "$P/third_party/terminal-view/src/main/java" "$H/gen" -name '*.java' > "$H/java-sources"
javac -source 17 -target 17 -classpath "$ANDROID:$J/annotation-jvm-1.9.0.jar:$J/kotlin-stdlib-2.0.21.jar" -d "$H/classes" @"$H/java-sources"
RUNTIME="$J/kotlin-stdlib-2.0.21.jar:$J/commons-compress-1.27.1.jar:$J/commons-io-2.16.1.jar:$J/commons-codec-1.17.1.jar:$J/commons-lang3-3.16.0.jar:$J/annotations-13.0.jar:$J/annotation-jvm-1.9.0.jar"
java -Xmx1536m -cp "$J/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$ANDROID:$H/classes:$RUNTIME" -d "$H/kclasses" $(find "$P/app/src/main/java" -name '*.kt')
jar cf "$H/java.jar" -C "$H/classes" .
jar cf "$H/kotlin.jar" -C "$H/kclasses" .
java -Xmx1024m -cp "$J/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$H/kclasses" -classpath "$ANDROID:$H/classes:$H/kclasses:$RUNTIME:$J/junit-4.13.2.jar:$J/hamcrest-core-1.3.jar" -d "$H/tests" $(find "$P/app/src/test" -name '*.kt')
testclasses=$(find "$P/app/src/test" -name '*.kt' -printf '%f\n' | sed 's/\.kt$//' | sed 's/^/org.denialdroid.app./' | xargs)
java -cp "$H/tests:$H/kclasses:$H/classes:$ANDROID:$RUNTIME:$J/junit-4.13.2.jar:$J/hamcrest-core-1.3.jar" org.junit.runner.JUnitCore $testclasses
IFS=: read -ra libs <<< "$RUNTIME"
"$A/d8" --release --min-api 31 --lib "$ANDROID" --output "$H/dex" "$H/java.jar" "$H/kotlin.jar" "${libs[@]}"
python3 "$P/scripts/package-direct.py" "$P" "$H"
mkdir -p "$(dirname "$OUT")"
"$A/zipalign" -P 16 -f 4 "$H/unsigned.apk" "$OUT"
"$A/zipalign" -c -P 16 4 "$OUT"
