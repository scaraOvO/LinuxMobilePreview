#!/bin/bash
# Build ARM64 GNU/Linux guest client libraries, not Bionic and not an APK.
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: $0 NEW_BUILD_DIR HOST_WAYLAND_PREFIX"; exit 2; }
V=$(cd "$(dirname "$0")" && pwd)
S=$(realpath "$V/../../../graphics/vendor/source")
G=$(realpath "$2")
[[ -x "$G/bin/wayland-scanner" ]] || { echo "Provide built Wayland 1.23.1 host scanner prefix"; exit 1; }
"$G/bin/wayland-scanner" --version 2>&1 | grep 'wayland-scanner 1.23.1'
mkdir -p "$1"; D=$(realpath "$1")
[[ ! -e "$D/cross" ]] || { echo "Refusing existing cross build"; exit 1; }
mkdir -p "$D"/{dl,cross,src,ffi}
(cd "$S" && sha256sum -c SHA256SUMS)
# Cross-lock package digests were derived from verified Debian 13 trixie signed InRelease
# and its SHA256-validated binary-amd64 Packages.xz. No apt install or system writes.
python3 - "$V/cross-lock.json" "$D" <<'PY'
import hashlib,json,pathlib,subprocess,sys
lock=json.load(open(sys.argv[1])); root=pathlib.Path(sys.argv[2])
for p in lock:
    f=root/'dl'/pathlib.Path(p['Filename']).name
    if not f.exists():
        subprocess.run(['curl','--fail','--location','--proto','=https','--tlsv1.2','--retry','2','--output',str(f)+'.part','https://deb.debian.org/debian/'+p['Filename']],check=True)
        pathlib.Path(str(f)+'.part').rename(f)
    if hashlib.sha256(f.read_bytes()).hexdigest()!=p['SHA256'] or f.stat().st_size!=int(p['Size']):
        raise SystemExit(f'cross package digest mismatch: {f.name}')
    subprocess.run(['dpkg-deb','-x',str(f),str(root/'cross')],check=True)
PY
cat > "$D/aarch64-linux-gnu-gcc" <<'WRAPPER'
#!/bin/sh
D=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
export PATH="$D/cross/usr/bin:$PATH"
export LD_LIBRARY_PATH="$D/cross/usr/lib/x86_64-linux-gnu${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
exec "$D/cross/usr/bin/aarch64-linux-gnu-gcc-14" --sysroot="$D/cross" -B"$D/cross/usr/bin/" "$@"
WRAPPER
chmod +x "$D/aarch64-linux-gnu-gcc"
export PATH="$D:$D/cross/usr/bin:$PATH"
export LD_LIBRARY_PATH="$D/cross/usr/lib/x86_64-linux-gnu${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
tar xzf "$S/libffi-3.4.8.tar.gz" -C "$D/src"
tar xJf "$S/wayland-1.23.1.tar.xz" -C "$D/src"
(
 cd "$D/ffi"
 CC="$D/aarch64-linux-gnu-gcc" AR="$D/cross/usr/bin/aarch64-linux-gnu-ar" RANLIB="$D/cross/usr/bin/aarch64-linux-gnu-ranlib" "$D/src/libffi-3.4.8/configure" --host=aarch64-linux-gnu --prefix="$D/prefix" --enable-static --disable-shared --disable-docs CFLAGS="-O2 -fPIC"
 make -j"${JOBS:-4}"
 make install
)
cat > "$D/cross.ini" <<CONFIG
[binaries]
c = '$D/aarch64-linux-gnu-gcc'
ar = '$D/cross/usr/bin/aarch64-linux-gnu-ar'
strip = '$D/cross/usr/bin/aarch64-linux-gnu-strip'
pkg-config = '$(command -v pkg-config)'
[host_machine]
system = 'linux'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'
[properties]
needs_exe_wrapper = true
pkg_config_libdir = '$D/prefix/lib/pkgconfig'
[built-in options]
pkg_config_path = ['$D/prefix/lib/pkgconfig']
c_args = ['-fPIC']
CONFIG
cat > "$D/native.ini" <<CONFIG
[binaries]
pkg-config = '$(command -v pkg-config)'
[built-in options]
pkg_config_path = ['$G/lib/pkgconfig']
CONFIG
meson setup "$D/wayland" "$D/src/wayland-1.23.1" --cross-file "$D/cross.ini" --native-file "$D/native.ini" --prefix "$D/prefix" --libdir lib -Ddefault_library=static -Db_staticpic=true -Ddocumentation=false -Ddtd_validation=false -Dtests=false -Dscanner=false
meson compile -C "$D/wayland" -j "${JOBS:-4}"
meson install -C "$D/wayland"
P=$(realpath "$V/../../../graphics/vendor/protocols")
"$D/aarch64-linux-gnu-gcc" -Wall -Wextra -Werror -I"$D/prefix/include" -I"$P" "$V/guest-link-smoke.c" "$P/xdg-shell-protocol.c" -L"$D/prefix/lib" -lwayland-client -lffi -lm -pthread -Wl,-z,defs -Wl,-z,max-page-size=65536 -o "$D/guest-link-smoke"
readelf -h "$D/guest-link-smoke" | grep AArch64
readelf -lW "$D/guest-link-smoke" | grep -F '/lib/ld-linux-aarch64.so.1'
readelf -lW "$D/guest-link-smoke" | awk '/LOAD /{print;if($NF!="0x10000")bad=1;seen=1} END{exit(!seen||bad)}'
readelf -d "$D/guest-link-smoke" | grep NEEDED
readelf --version-info "$D/guest-link-smoke" | grep -o 'GLIBC_[0-9.]*' | sort -Vu
echo "GNU AArch64 Wayland client link passed. Guest ELF was NOT executed."
