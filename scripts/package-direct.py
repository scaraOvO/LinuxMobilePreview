"""Assemble fresh compiled Android classes and actual native libraries."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED
import sys
p,h=map(Path,sys.argv[1:])
with ZipFile(h/'resources.apk') as r,ZipFile(h/'unsigned.apk','w',ZIP_DEFLATED) as z:
    for entry in r.infolist(): z.writestr(entry,r.read(entry))
    for f in (h/'dex').glob('classes*.dex'): z.write(f,f.name)
    for root in (p/'app/src/main/assets',p/'denial-port/presentation/prebuilt/arm64'):
        for f in root.rglob('*'):
            if f.is_file(): z.write(f,'assets/'+str(f.relative_to(root)))
    for f in (p/'app/src/main/jniLibs/arm64-v8a').glob('*.so'):
        z.write(f,'lib/arm64-v8a/'+f.name,ZIP_STORED)
    z.write(h/'libtermux.so','lib/arm64-v8a/libtermux.so',ZIP_STORED)
    for f in [p/'LICENSE',p/'THIRD_PARTY.md',p/'third_party/TERMUX-LICENSE.md']:
        z.write(f,'assets/licenses/'+f.name)
    for f in (p/'third_party/licenses').rglob('*'):
        if f.is_file(): z.write(f,'assets/licenses/termux/'+f.name)
with ZipFile(h/'unsigned.apk') as z:
    assert z.testzip() is None
    assert len(z.namelist())==len(set(z.namelist()))
    assert z.read('classes.dex')==(h/'dex/classes.dex').read_bytes()
    assert z.read('lib/arm64-v8a/libddwayland.so')==(p/'app/src/main/jniLibs/arm64-v8a/libddwayland.so').read_bytes()
    assert z.read('assets/guest-gpu-probe.py')==(p/'app/src/main/assets/guest-gpu-probe.py').read_bytes()
    assert all(n.startswith('lib/arm64-v8a/') for n in z.namelist() if n.startswith('lib/'))
