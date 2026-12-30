#!/bin/bash
# Rebuild Wayland host tooling and ARM64 Android static graphics dependencies.
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: $0 NDK_R28C_DIR NEW_OUTPUT_DIRECTORY"; exit 2; }
SRC=$(cd "$(dirname "$0")" && pwd)
NDK=$(realpath "$1")/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$2"
B=$(realpath "$2")
[[ ! -e "$B/src" ]] || { echo "Output directory already contains build sources"; exit 1; }
for command in meson ninja gcc make pkg-config tar sha256sum readelf; do command -v "$command" >/dev/null; done
(cd "$SRC" && sha256sum -c SHA256SUMS)
mkdir -p "$B"/{src,host/ffi,android/ffi,protocols}
tar xJf "$SRC/wayland-1.23.1.tar.xz" -C "$B/src"
tar xJf "$SRC/wayland-protocols-1.40.tar.xz" -C "$B/src"
tar xzf "$SRC/libffi-3.4.8.tar.gz" -C "$B/src"
JOBS=${JOBS:-4}
(
  cd "$B/host/ffi"
  "$B/src/libffi-3.4.8/configure" --prefix="$B/host/prefix" --enable-static --disable-shared --disable-docs CFLAGS="-O2 -fPIC"
  make -j"$JOBS"; make install
)
(
  cd "$B/android/ffi"
  CC="$NDK/aarch64-linux-android26-clang" CXX="$NDK/aarch64-linux-android26-clang++" AR="$NDK/llvm-ar" RANLIB="$NDK/llvm-ranlib" "$B/src/libffi-3.4.8/configure" --host=aarch64-linux-android --prefix="$B/android/prefix" --enable-static --disable-shared --disable-docs CFLAGS="-O2 -fPIC"
  make -j"$JOBS"; make install
)
export PKG_CONFIG_PATH="$B/host/prefix/lib/pkgconfig"
meson setup "$B/host/wayland" "$B/src/wayland-1.23.1" --prefix "$B/host/prefix" --libdir lib -Ddefault_library=static -Db_staticpic=true -Ddocumentation=false -Ddtd_validation=false -Dtests=false
meson compile -C "$B/host/wayland" -j "$JOBS"
meson install -C "$B/host/wayland"
while read -r kind file; do
  "$B/host/prefix/bin/wayland-scanner" "$kind" "$B/src/wayland-protocols-1.40/stable/xdg-shell/xdg-shell.xml" "$B/protocols/$file"
done <<'PROTOCOLS'
client-header xdg-shell-client-protocol.h
server-header xdg-shell-server-protocol.h
private-code xdg-shell-protocol.c
PROTOCOLS
cp "$B/src/wayland-protocols-1.40/stable/xdg-shell/xdg-shell.xml" "$B/protocols/"

TEXT_XML="$B/src/wayland-protocols-1.40/unstable/text-input/text-input-unstable-v3.xml"
if [[ -f "$TEXT_XML" ]]; then
  "$B/host/prefix/bin/wayland-scanner" client-header "$TEXT_XML" "$B/protocols/text-input-unstable-v3-client-protocol.h"
  "$B/host/prefix/bin/wayland-scanner" server-header "$TEXT_XML" "$B/protocols/text-input-unstable-v3-server-protocol.h"
  "$B/host/prefix/bin/wayland-scanner" private-code "$TEXT_XML" "$B/protocols/text-input-unstable-v3-protocol.c"
  cp "$TEXT_XML" "$B/protocols/text-input-unstable-v3.xml"
fi

while read -r kind file; do
  "$B/host/prefix/bin/wayland-scanner" "$kind" "$B/src/wayland-protocols-1.40/unstable/text-input/text-input-unstable-v3.xml" "$B/protocols/$file"
done <<'TEXT_INPUT_PROTOCOL'
client-header text-input-unstable-v3-client-protocol.h
server-header text-input-unstable-v3-server-protocol.h
private-code text-input-unstable-v3-protocol.c
TEXT_INPUT_PROTOCOL
cp "$B/src/wayland-protocols-1.40/unstable/text-input/text-input-unstable-v3.xml" "$B/protocols/"
cat > "$B/android/cross.ini" <<CONFIG
[binaries]
c = '$NDK/aarch64-linux-android26-clang'
cpp = '$NDK/aarch64-linux-android26-clang++'
ar = '$NDK/llvm-ar'
strip = '$NDK/llvm-strip'
pkg-config = '$(command -v pkg-config)'
[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'
[properties]
needs_exe_wrapper = true
pkg_config_libdir = '$B/android/prefix/lib/pkgconfig'
[built-in options]
pkg_config_path = ['$B/android/prefix/lib/pkgconfig']
c_args = ['-fPIC']
c_link_args = ['-Wl,-z,max-page-size=16384']
CONFIG
cat > "$B/android/native.ini" <<CONFIG
[binaries]
pkg-config = '$(command -v pkg-config)'
[built-in options]
pkg_config_path = ['$B/host/prefix/lib/pkgconfig']
CONFIG
meson setup "$B/android/wayland" "$B/src/wayland-1.23.1" --cross-file "$B/android/cross.ini" --native-file "$B/android/native.ini" --prefix "$B/android/prefix" --libdir lib -Ddefault_library=static -Db_staticpic=true -Ddocumentation=false -Ddtd_validation=false -Dtests=false -Dscanner=false
meson compile -C "$B/android/wayland" -j "$JOBS"
meson install -C "$B/android/wayland"
# Test actual protocol wire handling and fd passing using Unix socketpair.
gcc -Wall -Wextra -Werror -I"$B/host/prefix/include" -I"$B/protocols" "$SRC/wayland-smoke.c" "$B/protocols/xdg-shell-protocol.c" -L"$B/host/prefix/lib" -lwayland-server -lwayland-client -lffi -lm -pthread -o "$B/host/smoke"
"$B/host/smoke"
# Test NDK's Android linker with strict undefined-symbol checking and 16KiB pages.
"$NDK/aarch64-linux-android26-clang" -fPIC -shared -Wl,-z,defs -Wl,-z,max-page-size=16384 -I"$B/android/prefix/include" -I"$B/protocols" "$SRC/link-smoke.c" "$B/protocols/xdg-shell-protocol.c" -L"$B/android/prefix/lib" -lwayland-server -lwayland-client -lffi -lm -o "$B/android/libsmoke.so"
readelf -h "$B/android/libsmoke.so" | grep AArch64
readelf -lW "$B/android/libsmoke.so" | awk '/LOAD / {print; if($NF!="0x4000") bad=1; seen=1} END{exit (!seen||bad)}'
mkdir -p "$B/android-arm64"/{include,lib}
cp "$B/android/prefix/include/"{ffi.h,ffitarget.h,wayland-*.h} "$B/android-arm64/include/"
cp "$B/android/prefix/lib/"{libffi.a,libwayland-server.a,libwayland-client.a} "$B/android-arm64/lib/"
echo "Built dependencies in $B/android-arm64; generated protocols in $B/protocols; host scanner+libs in $B/host/prefix"
