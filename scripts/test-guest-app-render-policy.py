import importlib.util
from pathlib import Path
from tempfile import TemporaryDirectory
import json
import unittest

p=Path(__file__).resolve().parents[1]/"app/src/main/assets/guest-app-render-policy.py"
spec=importlib.util.spec_from_file_location("policy",p)
policy=importlib.util.module_from_spec(spec)
spec.loader.exec_module(policy)

class PolicyTests(unittest.TestCase):
    def test_split(self):
        r=policy.isolated_defaults([], [Path("/usr/share/vulkan/icd.d/lvp_icd.aarch64.json")])["applicationEnvironment"]["default"]
        self.assertEqual(r["LIBGL_ALWAYS_SOFTWARE"], "1")
        self.assertEqual(r["VK_DRIVER_FILES"], "/usr/share/vulkan/icd.d/lvp_icd.aarch64.json")
        for k in ("GALLIUM_DRIVER","LD_LIBRARY_PATH","MESA_LOADER_DRIVER_OVERRIDE","EGL_PLATFORM","VK_ICD_FILENAMES"):
            self.assertIsNone(r[k])
    def test_patched_icd_child_only(self):
        r=policy.isolated_defaults([],[], "gpu-wsi")["applicationEnvironment"]["default"]
        self.assertEqual(r["VK_DRIVER_FILES"],"/opt/denialdroid/mesa-gpu-shm1/share/vulkan/icd.d/freedreno_icd.armv8.json")
        self.assertEqual(r["LD_LIBRARY_PATH"],"/opt/denialdroid/mesa-gpu-shm1/lib")
        self.assertEqual(r["DENIALDROID_GPU_SHM"],"1")
        self.assertIsNone(r["LIBGL_ALWAYS_SOFTWARE"])
        self.assertIsNone(r["DENIALDROID_WSI_TRACE_PROBE"])
        baseline=policy.isolated_defaults([],[])["applicationEnvironment"]["default"]
        self.assertEqual(baseline["LIBGL_ALWAYS_SOFTWARE"],"1")
        self.assertIsNone(baseline["VK_DRIVER_FILES"])
        self.assertIsNone(baseline["DENIALDROID_GPU_SHM"])
    def test_preserve_existing(self):
        with TemporaryDirectory() as t:
            f=Path(t)/"denial/settings.json"
            f.parent.mkdir()
            original={"version":11, "applicationEnvironment":{"default":{"TERM":"xterm"},"applications":{"kitty.desktop":{"TERM":"kitty"}}},"custom":{"x":2}}
            f.write_text(json.dumps(original))
            r=policy.isolated_defaults([t],[])
            self.assertEqual(r["applicationEnvironment"]["default"]["TERM"],"xterm")
            self.assertEqual(r["applicationEnvironment"]["applications"]["kitty.desktop"],{"TERM":"kitty"})
            self.assertEqual(r["custom"],original["custom"])
            self.assertEqual(json.loads(f.read_text()),original)
    def test_old_schema(self):
        with TemporaryDirectory() as t:
            f=Path(t)/"denial/settings.json"
            f.parent.mkdir()
            f.write_text('{"applicationEnvironment":{"LANG":"C.UTF-8"}}')
            r=policy.isolated_defaults([t],[])["applicationEnvironment"]
            self.assertEqual(r["default"]["LANG"],"C.UTF-8")
            self.assertIsNone(r["default"]["VK_DRIVER_FILES"])
    def test_invalid_not_silently_replaced(self):
        with TemporaryDirectory() as t:
            f=Path(t)/"denial/settings.json"
            f.parent.mkdir()
            f.write_text('{"applicationEnvironment":7}')
            with self.assertRaises(ValueError):
                policy.isolated_defaults([t],[])

unittest.main()
