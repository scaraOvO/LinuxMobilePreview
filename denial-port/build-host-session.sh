#!/bin/sh
# Build the genuine upstream deniald with the explicit host first-frame mode.
# Run after applying the complete patch series. Do not use Bionic libc here.
set -eu
source=${1:?usage: build-host-session.sh /path/to/patched/Denial}
target=${TARGET:-native}
sysroot=${SYSROOT:?set SYSROOT to extracted Debian development/runtime packages}
present=${PRESENT_LIB_DIR:?set PRESENT_LIB_DIR to directory containing matching GNU libdenialdroid_present.so}
test -f "$present/libdenialdroid_present.so"
test -f "$source/compositor/Cargo.lock"
export CARGO_PROFILE_DEV_DEBUG=0 CARGO_PROFILE_DEV_INCREMENTAL=false
if [ "$target" = native ]; then
    multiarch=${MULTIARCH:-$(gcc -dumpmachine)}
    export PKG_CONFIG_SYSROOT_DIR="$sysroot"
    export PKG_CONFIG_LIBDIR="$sysroot/usr/lib/$multiarch/pkgconfig:$sysroot/usr/share/pkgconfig"
    export LIBRARY_PATH="$present:$sysroot/usr/lib/$multiarch${LIBRARY_PATH:+:$LIBRARY_PATH}"
    cd "$source/compositor"
    cargo +1.98.0 build --locked --features flutter,host-presented --bin deniald
elif [ "$target" = aarch64-unknown-linux-gnu ]; then
    export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_GNU_LINKER="${CC_ARM64:?provide Debian ARM64 GNU linker/compiler}"
    export CC_aarch64_unknown_linux_gnu="$CC_ARM64"
    export AR_aarch64_unknown_linux_gnu="${AR_ARM64:?provide Debian ARM64 GNU ar}"
    export PKG_CONFIG_SYSROOT_DIR_aarch64_unknown_linux_gnu="$sysroot"
    export PKG_CONFIG_LIBDIR_aarch64_unknown_linux_gnu="$sysroot/usr/lib/aarch64-linux-gnu/pkgconfig:$sysroot/usr/share/pkgconfig"
    export PKG_CONFIG_ALLOW_CROSS_aarch64_unknown_linux_gnu=1
    export CARGO_TARGET_AARCH64_UNKNOWN_LINUX_GNU_RUSTFLAGS="-L native=$sysroot/usr/lib/aarch64-linux-gnu -L native=$present -C link-arg=-Wl,-rpath-link,$sysroot/usr/lib/aarch64-linux-gnu -C link-arg=-Wl,-z,max-page-size=65536"
    cd "$source/compositor"
    cargo +1.98.0 build --locked --features flutter,host-presented --bin deniald --target "$target"
else
    echo "Unsupported GNU target: $target" >&2; exit 2
fi
