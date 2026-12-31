#!/usr/bin/env python3
"""Combine freshly compiled host APK with separately cross-built ICD archive.
Only the two finished driver asset files may be added/replaced before signing.
"""
from pathlib import Path
from zipfile import ZipFile,ZIP_DEFLATED
import sys
src, assets, out=map(Path,sys.argv[1:])
names=["mesa-turnip-wsi1.tar.gz","mesa-turnip-wsi1.tar.gz.sha256"]
replacement={"assets/"+n:(assets/n).read_bytes() for n in names}
with ZipFile(src) as before,ZipFile(out,"w",ZIP_DEFLATED) as after:
    assert not any(n.startswith("META-INF/") and n.endswith((".RSA",".SF",".DSA")) for n in before.namelist())
    for entry in before.infolist():
        if entry.filename not in replacement:
            after.writestr(entry,before.read(entry))
    for k,v in replacement.items():
        after.writestr(k,v)
with ZipFile(src) as before,ZipFile(out) as after:
    assert after.testzip() is None and len(after.namelist())==len(set(after.namelist()))
    assert set(after.namelist())==set(before.namelist())|set(replacement)
    for n in after.namelist():
        assert after.read(n)==(replacement[n] if n in replacement else before.read(n)),n
print("Combined fresh host APK with exactly two verified experimental driver assets")
