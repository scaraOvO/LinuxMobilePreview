#!/usr/bin/env python3
"""Set real upstream Denial applicationEnvironment defaults for one session.

No desktop entries, user settings or system Mesa installation are edited.
The private directory is removed at the end of the session.
"""
from pathlib import Path
import json
import os
import sys


def isolated_defaults(source_dirs, lvp_files, mode="software"):
    document = {}
    for d in source_dirs:
        if not Path(d).is_absolute():
            continue
        path = Path(d) / "denial/settings.json"
        if path.is_file():
            document = json.loads(path.read_text())
            if not isinstance(document, dict):
                raise ValueError("Denial default settings are not a JSON object")
            break
    old = document.get("applicationEnvironment", {})
    if not isinstance(old, dict):
        raise ValueError("invalid applicationEnvironment")
    if all(v is None or isinstance(v, str) for v in old.values()):
        old = {"default": old, "applications": {}}
    defaults = old.setdefault("default", {})
    if not isinstance(defaults, dict):
        raise ValueError("invalid applicationEnvironment.default")
    # EGL surfaceless and the custom driver prefix are compositor-only.
    # Preserve explicit existing user (higher-priority) and per-app overrides.
    # The compatibility mode deliberately sets these defaults for all children.
    defaults.update({
        "EGL_PLATFORM": None,
        "GALLIUM_DRIVER": None,
        "MESA_LOADER_DRIVER_OVERRIDE": None,
        "LD_LIBRARY_PATH": None,
        "VK_ICD_FILENAMES": None,
        "VK_DRIVER_FILES": str(lvp_files[0]) if lvp_files else None,
        "LIBGL_ALWAYS_SOFTWARE": "1",
        "DENIALDROID_CLIENT_SOFTWARE": None,
        "DENIALDROID_GPU_SHM": None,
        "MESA_VK_WSI_DEBUG": None,
    })
    if mode == "gpu-wsi":
        defaults.update({
            "GALLIUM_DRIVER":"zink",
            "MESA_LOADER_DRIVER_OVERRIDE":"zink",
            "LD_LIBRARY_PATH":"/opt/denialdroid/mesa-gpu-shm1/lib",
            "VK_DRIVER_FILES":"/opt/denialdroid/mesa-gpu-shm1/share/vulkan/icd.d/freedreno_icd.armv8.json",
            "DENIALDROID_GPU_SHM":"1",
            "LIBGL_ALWAYS_SOFTWARE":None,
            "DENIALDROID_WSI_TRACE_PROBE":None,
            "DENIALDROID_CLIENT_WSI":None,
        })
    elif mode != "software":
        raise ValueError("unknown guest rendering mode")
    document["applicationEnvironment"] = old
    return document


def main():
    destination = Path(sys.argv[1]) / "denial/settings.json"
    if not destination.parent.parent.is_dir():
        raise ValueError("session-owned config directory must exist")
    sources = (os.environ.get("XDG_CONFIG_DIRS") or "/etc/xdg").split(":")
    lvp = sorted(p for p in Path("/usr/share/vulkan/icd.d").glob("lvp_icd*.json")
                 if p.is_file() and "x86" not in p.name and "i686" not in p.name)
    mode=sys.argv[2] if len(sys.argv)>2 else "software"
    doc = isolated_defaults(sources, lvp, mode)
    destination.parent.mkdir(mode=0o700, exist_ok=False)
    with destination.open("x") as f:
        json.dump(doc, f)
    destination.chmod(0o600)
    if mode == "gpu-wsi":
        print("Guest application policy: patched Zink + Turnip GPU SHM readback; actual application rendering not yet verified")
    else:
        print("Guest application policy: independent Debian software EGL/GLES; Vulkan ICD: "
              + (str(lvp[0]) if lvp else "system loader (Lavapipe manifest not found)"))
    print("Guest compositor GPU environment unchanged; child renderer not yet verified")


if __name__ == "__main__":
    main()
