"""Verify a same-release signed x64 donor package, extracting ICU data only.

No guest or foreign binary is executed and no package is installed.
"""
import hashlib
import json
import pathlib
import subprocess
import tarfile
import tempfile

HERE = pathlib.Path(__file__).resolve().parent
LOCK = json.loads((HERE / "release-lock.json").read_text())

def require(condition, message):
    if not condition:
        raise ValueError(message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def verified_icu(package):
    p = pathlib.Path(package).resolve()
    a = LOCK["icu_alternate"]
    require(p.is_file() and p.name == a["file"], "expected exact signed same-version amd64 donor .deb")
    sig = pathlib.Path(str(p) + ".sig")
    require(sig.is_file(), "missing upstream detached signature")
    require(sha(p.read_bytes()) == a["sha256"], "donor archive SHA-256 mismatch")
    with tempfile.TemporaryDirectory(prefix="denial-icu-gpg-") as tmp:
        kr = str(pathlib.Path(tmp) / "denial.gpg")
        base = ["gpg", "--batch", "--homedir", tmp]
        subprocess.run(base + ["--dearmor", "--output", kr, str(HERE / "denial-repo-key.asc")], check=True)
        base += ["--no-auto-key-retrieve", "--no-default-keyring", "--keyring", kr]
        fprs = subprocess.check_output(base + ["--with-colons", "--fingerprint"], text=True)
        first = next((line.split(":")[9] for line in fprs.splitlines() if line.startswith("fpr:")), "")
        require(first == LOCK["signing_primary_fingerprint"], "donor verification key mismatch")
        stat = subprocess.check_output(base + ["--status-fd", "1", "--verify", str(sig), str(p)], text=True)
        signatures = [line for line in stat.splitlines() if line.startswith("[GNUPG:] VALIDSIG ")]
        require(len(signatures) == 1 and signatures[0].split()[-1] == first, "donor signature fingerprint mismatch")
    pkg_field=lambda k: subprocess.check_output(["dpkg-deb","-f",str(p),k], text=True).strip()
    require(pkg_field("Package")=="denial-flutter-engine" and pkg_field("Architecture")==a["architecture"]
            and pkg_field("Version")==LOCK["version"], "donor package identity mismatch")
    target = {
        "usr/lib/denial/flutter/data/icudtl.dat": 2_000_000,
        "usr/share/denial/flutter-engine/SOURCE_LOCK.json": 10_000,
        "usr/share/denial/flutter-engine/manifest.json": 100_000,
    }
    found = {}
    with subprocess.Popen(["dpkg-deb", "--fsys-tarfile", str(p)], stdout=subprocess.PIPE) as proc:
        with tarfile.open(fileobj=proc.stdout, mode="r|") as tf:
            for m in tf:
                name=m.name.removeprefix("./")
                if name not in target:
                    continue
                require(m.isfile() and 0 < m.size <= target[name] and name not in found, "unsafe donor payload")
                found[name]=tf.extractfile(m).read()
        # Explicitly consume trailing tar padding before waiting for dpkg-deb.
        proc.stdout.read()
        require(proc.wait() == 0, "donor package read failed")
    require(set(found)==set(target), "donor metadata or ICU data missing")
    icu=found["usr/lib/denial/flutter/data/icudtl.dat"]
    sl=found["usr/share/denial/flutter-engine/SOURCE_LOCK.json"]
    manifest=json.loads(found["usr/share/denial/flutter-engine/manifest.json"])
    require(sha(sl)==LOCK["source_lock_sha256"], "donor source lock mismatch")
    require(manifest["source_lock"]["sha256"]==LOCK["source_lock_sha256"], "donor manifest source lock mismatch")
    require(manifest["compatibility"]["flutter_engine_abi"]==LOCK["engine_abi"], "donor ABI mismatch")
    require(manifest["artifacts"]["libflutter_engine_sha256"]==a["engine_sha256"], "donor manifest engine identity mismatch")
    require(manifest["artifacts"]["icudtl_sha256"]==LOCK["icu_manifest_sha256"], "donor manifest ICU identity mismatch")
    require(len(icu)==a["icu_bytes"] and sha(icu)==LOCK["icu_manifest_sha256"], "donor ICU actual SHA-256/size mismatch")
    return icu
