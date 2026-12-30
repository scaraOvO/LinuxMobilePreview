#!/usr/bin/env python3
"""Explicitly create a separate ICU-only candidate from signed x64 donor."""
import argparse
import hashlib
import pathlib
import shutil
import subprocess
import sys
from icu_alternate import LOCK, verified_icu

ap=argparse.ArgumentParser(description=__doc__)
ap.add_argument("original_extracted_arm_guest")
ap.add_argument("new_candidate_directory")
ap.add_argument("signed_amd64_engine_deb",help="Official exact v0.7.14 donor .deb and adjacent .sig")
args=ap.parse_args()
src=pathlib.Path(args.original_extracted_arm_guest).resolve()
dst=pathlib.Path(args.new_candidate_directory).resolve()
p=pathlib.Path(args.signed_amd64_engine_deb).resolve()
rel=pathlib.Path("usr/lib/denial/flutter/data/icudtl.dat")
if dst.exists() or src==dst or src in dst.parents:
    raise SystemExit("Refusing existing or nested destination; original must remain untouched")
if not (src/rel).is_file():
    raise SystemExit("Original extracted engine package missing")
old=(src/rel).read_bytes()
if hashlib.sha256(old).hexdigest()!=LOCK["icu_signed_deb_sha256"]:
    raise SystemExit("Original ICU identity differs from signed ARM package; refusing substitution")
# Ensure original source/engine metadata remain exactly the known source state.
from icu_alternate import sha
for relpath, expected in [
    ("usr/lib/denial/flutter/lib/libflutter_engine.so",LOCK["engine_sha256"]),
    ("usr/share/denial/flutter-engine/SOURCE_LOCK.json",LOCK["source_lock_sha256"]),
]:
    path=src/relpath
    if not path.is_file() or sha(path.read_bytes())!=expected:
        raise SystemExit("Original source/engine lock mismatch; refusing substitution")
try:
    icu=verified_icu(p)
except (ValueError,subprocess.CalledProcessError) as e:
    raise SystemExit(f"Signed donor rejected: {e}")
# Copy extraction only; keep symlinks as symlinks without following them.
shutil.copytree(src,dst,symlinks=True)
target=dst/rel
if target.is_symlink() or dst not in target.resolve().parents:
    raise SystemExit("Candidate ICU destination is unsafe; refusing write")
target.write_bytes(icu)
assert (src/rel).read_bytes()==old, "Original donor was unexpectedly modified"
subprocess.run([sys.executable,str(pathlib.Path(__file__).with_name("check-guest.py")),
                str(dst),"--signed-icu-package",str(p)],check=True)
print("Created independent ICU-only candidate. Official ARM package bytes preserved.")
print("Do not launch this candidate unless guest graphics/backend/runtime compatibility has also been validated.")
