#!/usr/bin/env python3
"""Execute the actual host lifetime helper and its unit test without a GUI."""
import pathlib, subprocess, sys, tempfile
src=(pathlib.Path(sys.argv[1])/"compositor/src/bin/deniald/host_session.rs").read_text()
helper=src[src.index("const FIRST_FRAME_LIMIT"):src.index("pub(super) fn run")]
tests=src[src.index("#[cfg(test)]\nmod lifetime_tests"):]
with tempfile.TemporaryDirectory() as d:
    p=pathlib.Path(d)
    (p/"lifetime.rs").write_text("use std::time::Duration;\n"+helper+"\n"+tests)
    subprocess.run(["rustc","--edition=2024","--test",str(p/"lifetime.rs"),"-o",str(p/"lifetime")],check=True)
    subprocess.run([str(p/"lifetime"),"--nocapture"],check=True)
