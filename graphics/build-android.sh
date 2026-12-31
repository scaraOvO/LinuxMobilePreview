#!/bin/sh
# Build the genuine Wayland server + Android Surface JNI, not Denial Mobile.
set -eu
base=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
ndk="${1:?usage: graphics/build-android.sh /path/to/android-ndk-r28c}"
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
cc="$toolchain/aarch64-linux-android26-clang"
out="$base/../app/src/main/jniLibs/arm64-v8a/libddwayland.so"
mkdir -p "$(dirname "$out")"
"$cc" -O2 -std=c11 -fPIC -fstack-protector-strong -Wall -Wextra -Werror \
    -I"$base/server" -I"$base/vendor/android-arm64/include" -I"$base/vendor/protocols" \
    -DDDW_ENABLE_TEXT_INPUT -shared "$base/server/dd_wayland.c" "$base/android/bridge.c" "$base/android/egl_present.c" "$base/vendor/protocols/xdg-shell-protocol.c" "$base/vendor/protocols/text-input-unstable-v3-protocol.c" \
    -Wl,--start-group "$base/vendor/android-arm64/lib/libwayland-server.a" "$base/vendor/android-arm64/lib/libffi.a" -Wl,--end-group \
    -landroid -llog -lm -ldl -lEGL -lGLESv2 -Wl,-z,defs -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
    -o "$out"
readelf -h "$out" | grep AArch64
readelf -lW "$out" | grep ' LOAD '
