#!/usr/bin/env python3
"""Reassemble an unsigned, freshly built APK with the finalized guest ELF.

This supports parallel host/guest compilation in one build. Only the selected
actual GNU/Linux asset is replaced; all other APK entry bytes are verified
unchanged before zipalign and signing. Full build-direct-dev12.sh can rebuild
the entire APK from the final sources without this incremental step.
"""
import sys
from pathlib import Path
from zipfile import ZipFile
src, binary, output = map(Path, sys.argv[1:])
name = "assets/deniald-preview"
assert src != output
assert binary.read_bytes()[:4] == b"\x7fELF"
with ZipFile(src) as before, ZipFile(output,"w") as after:
    assert before.namelist().count(name)==1
    assert not any(n.startswith("META-INF/") and n.endswith((".RSA",".SF",".DSA")) for n in before.namelist())
    for entry in before.infolist():
        after.writestr(entry,binary.read_bytes() if entry.filename==name else before.read(entry))
with ZipFile(src) as before, ZipFile(output) as after:
    assert before.namelist()==after.namelist()
    assert after.testzip() is None
    for entry in before.namelist():
        assert after.read(entry)==(binary.read_bytes() if entry==name else before.read(entry)),entry
print("Repack verified: only the final GNU/Linux guest binary changed")
