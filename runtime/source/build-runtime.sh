#!/bin/bash
set -euo pipefail
SOURCE=$(cd "$(dirname "$0")" && pwd)
[ "$#" = 2 ] || { echo "Usage $0 NDK_DIR OUTPUT_DIR"; exit 2; }
NDK=$(realpath "$1")/toolchains/llvm/prebuilt/linux-x86_64/bin
mkdir -p "$2"
OUT=$(realpath "$2")
D=$(mktemp -d)
trap 'rm -rf "$D"' EXIT
cd "$D"
(cd "$SOURCE" && sha256sum -c SHA256SUMS)
tar xzf "$SOURCE/proot-38186ea.tar.gz"
tar xzf "$SOURCE/shmem.tar.gz"
patch -d proot-src -p1 < "$SOURCE/proot.patch"
patch -d libandroid-shmem-0.7 -p1 < "$SOURCE/shmem.patch"
dpkg-deb -x "$SOURCE/libtalloc.deb" termux
mkdir -p deps/include/sys deps/lib
cp termux/data/data/com.termux/files/usr/include/talloc.h deps/include/
cp libandroid-shmem-0.7/shm.h deps/include/sys/shm.h
cp termux/data/data/com.termux/files/usr/lib/libtalloc.so.2.6.0 deps/lib/libtalloc.so
python3 - <<'PY'
from pathlib import Path
p=Path("deps/lib/libtalloc.so")
b=p.read_bytes()
for a,z in [(b'libtalloc.so.2\0', b'libtalloc.so\0'),(b'/data/data/com.termux/files/usr/lib\0',b'$ORIGIN\0')]:
    assert b.count(a)==1
    b=b.replace(a,z.ljust(len(a),b'\0'))
p.write_bytes(b)
PY
"$NDK/aarch64-linux-android26-clang" -fPIC -shared -O2 libandroid-shmem-0.7/shmem.c -Wl,-soname,libandroid-shmem.so -Wl,-z,max-page-size=16384 -Wl,--version-script=libandroid-shmem-0.7/exports.txt -llog -landroid -o deps/lib/libandroid-shmem.so
cd proot-src/src
ARGS=(CC="$NDK/aarch64-linux-android26-clang" LD="$NDK/aarch64-linux-android26-clang"
 STRIP="$NDK/llvm-strip" OBJCOPY="$NDK/llvm-objcopy" OBJDUMP="$NDK/llvm-objdump"
 PROOT_UNBUNDLE_LOADER=/nonexistent/denialdroid PROOT_WITH_LIBANDROID_SHMEM=1
 CPPFLAGS="-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE -I. -I$D/deps/include" 
 LDFLAGS="-L$D/deps/lib -ltalloc -landroid-shmem -Wl,-rpath,'\$\$ORIGIN' -Wl,-z,noexecstack -Wl,-z,max-page-size=16384")
make -j2 "${ARGS[@]}" loader/loader
python3 - <<'PY'
import subprocess
d={}
for line in subprocess.check_output(['readelf','-s','loader/loader'],text=True).splitlines():
    f=line.split()
    if len(f)==8 and f[-1] in ('pokedata_workaround','_start'): d[f[-1]]=int(f[1],16)
open('loader/loader-info.c','w').write('#include <unistd.h>\nconst ssize_t offset_to_pokedata_workaround=%d;\n'%(d['pokedata_workaround']-d['_start']))
PY
make -j"$(nproc)" "${ARGS[@]}" proot
cp proot "$OUT/libproot.so"
cp loader/loader "$OUT/libproot_loader.so"
cp "$D"/deps/lib/*.so "$OUT/"
"$NDK/llvm-strip" --strip-unneeded "$OUT/libproot.so"
"$NDK/llvm-strip" --strip-unneeded "$OUT/libandroid-shmem.so"
"$NDK/llvm-strip" --strip-all "$OUT/libproot_loader.so"
chmod 755 "$OUT"/*.so
python3 - "$OUT" <<'PY'
import pathlib,subprocess,sys
for f in pathlib.Path(sys.argv[1]).glob('*.so'):
    hdr=subprocess.check_output(['readelf','-h',str(f)],text=True)
    assert 'AArch64' in hdr
    loads=[s for s in subprocess.check_output(['readelf','-lW',str(f)],text=True).splitlines() if 'LOAD ' in s]
    assert loads and all(int(s.split()[-1],16)>=16384 for s in loads)
    print(f.name,'ARM64, 16KiB aligned')
PY
