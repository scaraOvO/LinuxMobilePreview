#!/usr/bin/env python3
"""Validate extracted *GNU/Linux guest* Denial files. Execute no guest code."""
import argparse
import hashlib
import json
import pathlib
import subprocess
import sys

lock = json.loads(pathlib.Path(__file__).with_name("release-lock.json").read_text())

failures=[]
def check(condition, message):
    if not condition:
        failures.append(message)
        print("FAIL: " + message, file=sys.stderr)

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def readelf(path, *args):
    return subprocess.check_output(["readelf", *args, str(path)], text=True)

def arm64(path):
    if not path.is_file(): raise SystemExit(f"FAIL: missing {path}")
    hdr = readelf(path, "-h")
    check("AArch64" in hdr and "ELF64" in hdr, f"not ARM64 ELF: {path}")

ap=argparse.ArgumentParser(description="Check extracted GNU/Linux guest; does not activate.")
ap.add_argument("guest_root")
ap.add_argument("--signed-icu-package", help="Explicit same-release signed amd64 donor .deb (plus .sig); validates exact ICU-only candidate, not original ARM payload")
args=ap.parse_args()
root=pathlib.Path(args.guest_root).resolve()
bundle = root / "usr/lib/denial/flutter"
metadata = root / "usr/share/denial/flutter-engine"
engine = bundle / "lib/libflutter_engine.so"
app = bundle / "lib/libapp.so"
deniald = root / "usr/bin/deniald"
for file in (engine, app, deniald, root / "usr/bin/denialctl"):
    arm64(file)

check(sha(engine) == lock["engine_sha256"], "engine SHA-256 mismatch")
check(sha(metadata / "SOURCE_LOCK.json") == lock["source_lock_sha256"], "source lock mismatch")
actual_icu = sha(bundle / "data/icudtl.dat")
if args.signed_icu_package:
    from icu_alternate import verified_icu
    try:
        candidate=verified_icu(args.signed_icu_package)
    except (ValueError, subprocess.CalledProcessError) as e:
        raise SystemExit(f"FAIL: signed ICU donor rejected: {e}")
    check(hashlib.sha256(candidate).hexdigest()==actual_icu, "candidate ICU differs from verified signed donor")
    check(actual_icu==lock["icu_manifest_sha256"], "candidate ICU differs from exact lock")
    print("Explicitly validating ICU-only candidate from same-release signed amd64 donor.")
else:
    check(actual_icu == lock["icu_signed_deb_sha256"], "ICU does not match the authenticated package bytes")
    check(actual_icu == lock["icu_manifest_sha256"], f"UPSTREAM ICU MANIFEST MISMATCH: authenticated package {actual_icu}, declared {lock['icu_manifest_sha256']}")
manifest = json.loads((metadata / "manifest.json").read_text())
check(manifest["compatibility"]["flutter_engine_abi"] == lock["engine_abi"], "engine ABI mismatch")
check(manifest["artifacts"]["libflutter_engine_sha256"] == lock["engine_sha256"], "manifest engine hash mismatch")
check(manifest["artifacts"]["icudtl_sha256"] == lock["icu_manifest_sha256"], "manifest ICU identity changed")
check(manifest["source_lock"]["sha256"] == lock["source_lock_sha256"], "manifest source hash mismatch")
ui = json.loads((bundle / ".denial-ui-source.json").read_text())
check(ui["source_revision"] == lock["source_revision"], "AOT source revision mismatch")
check(ui["flutter_generation"] == lock["engine_abi"], "AOT ABI mismatch")
check(ui["engine_source_lock_sha256"] == lock["source_lock_sha256"], "AOT engine lock mismatch")
check((bundle / "data/flutter_assets/AssetManifest.bin").is_file(), "Flutter assets missing")
dyn = readelf(engine, "-d")
check("libc.so.6" in dyn and "ld-linux-aarch64.so.1" in dyn, "engine not expected glibc ABI")
check("GLIBC_" in readelf(engine, "--version-info"), "engine GNU symbol version missing")
check("/lib/ld-linux-aarch64.so.1" in readelf(deniald, "-lW"), "deniald not expected glibc interpreter")
syms = readelf(engine, "--dyn-syms", "-W")
for symbol in ["FlutterEngineRun", "FlutterEngineInitialize", "FlutterEngineCreateAOTData",
               "DenialFlutterEngineRenderOutputsWithCompletion", "DenialFlutterEngineSetSceneComposer",
               "DenialFlutterEngineSetRenderOutputs"]:
    check(symbol in syms, f"required Denial embedder symbol missing: {symbol}")
app_symbols = readelf(app, "--dyn-syms", "-W")
for symbol in ["_kDartSnapshotBuildId", "_kDartSnapshotData", "_kDartSnapshotText"]:
    check(symbol in app_symbols, f"AOT runtime symbol missing: {symbol}")
if failures:
    print(f"BLOCKED: {len(failures)} check(s) failed. Do not activate this bundle.")
else:
    print("PASS: release engine, ICU, Flutter AOT assets and Rust deniald artifacts match locked source and ABI. This is static validation, NOT proof of runtime.")
print("ABI: AArch64 GNU/Linux glibc; NOT Android Bionic. No guest executables run.")
print("Engine metadata upstream aarch64_hardware_verified:", manifest.get("assurances", {}).get("aarch64_hardware_verified"))
print("Required native capabilities:", ", ".join(ui.get("required_native_capabilities", [])))

raise SystemExit(1 if failures else 0)
