import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("preview", Path(__file__).with_name("build-preview.py"))
preview = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preview)


class DownloadAssetsTest(unittest.TestCase):
    def world(self, directory):
        folder = directory / "world"
        (folder / "src").mkdir(parents=True)
        (folder / "src/index.js").write_text("export default {};\n")
        (folder / "package.json").write_text(json.dumps({
            "name": "cortico-world-craftai", "version": "0.6.0", "main": "./src/index.js",
            "private": True, "type": "module", "cortico": {"kind": "world", "api": 6},
            "files": ["src"]
        }))
        return folder

    def test_world_extract_first_layout_and_repeatability(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            world = self.world(root)
            a, b = root / "a", root / "b"
            a.mkdir()
            b.mkdir()
            first, manifest = preview.pack_world(world, a)
            next_file, _ = preview.pack_world(world, b)
            self.assertEqual(first.read_bytes(), next_file.read_bytes())
            self.assertEqual(manifest, {"version": "0.6.0", "corticoApi": 6})
            self.assertEqual([p.name for p in a.iterdir()], ["CraftAI-World-0.6.0.zip"])
            with zipfile.ZipFile(first) as archive:
                self.assertEqual(archive.namelist(), [
                    "CraftAI-World/package.json", "CraftAI-World/src/index.js"])
                self.assertIsNone(archive.testzip())

    def test_world_pack_rejects_untracked_source(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            world = self.world(root)
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "未跟踪文件"):
                preview.pack_world(world, out, {"package.json"})

    def test_world_pack_rejects_config_in_source_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            world = self.world(root)
            (world / "src/session.toml").write_text("fixture = true")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "额外文件"):
                preview.pack_world(world, out)


if __name__ == "__main__":
    unittest.main()
