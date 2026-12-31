#!/usr/bin/env python3
"""Fail closed when APK installer hashes diverge from authenticated release lock."""
import json
from pathlib import Path
import re

root = Path(__file__).resolve().parents[2]
lock = json.loads((root / "denial-port/toolchain/release-lock.json").read_text())
installer = (root / "app/src/main/assets/install-denial-preview.sh").read_text()
expected = {x["file"]: x["sha256"] for x in lock["assets"] + [lock["icu_alternate"]]}
actual = dict(re.findall(r"(?m)^fetch ([^\s]+) ([0-9a-f]+)$", installer))
assert actual == expected, f"Installer release pin mismatch: {actual.keys()} vs {expected.keys()}"
assert len(actual) == 3
for asset, digest in actual.items():
    assert re.fullmatch(r"[0-9a-f]{64}", digest), f"Malformed SHA-256: {asset}"
for key in ("source_lock_sha256", "engine_sha256", "icu_manifest_sha256", "icu_signed_deb_sha256"):
    digest = lock[key]
    assert re.fullmatch(r"[0-9a-f]{64}", digest)
    assert digest in installer, f"Missing bundle pin: {key}"
for digest in re.findall(r"'([0-9a-f]{40,80})'", installer):
    assert len(digest) == 64, f"Malformed bundle SHA-256: {digest}"
print("PASS: three release package hashes match the signed lock, all checksum lengths and bundle pins valid.")
