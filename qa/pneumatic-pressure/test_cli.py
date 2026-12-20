"""Verifier-only regression: malformed local evidence must exit with only a fixed code."""
import gzip
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
import zlib

import verify as v

RUN = "1234567890abcdef"
WORLD = "craftai-pneumatic-pressure-" + RUN
BODY = "f701195f-cd56-4783-813a-9786c2d54864"


def coherent_trace():
    """Synthetic receipt envelope to reach the real gzip reader, not a runtime result."""
    d = [None] * len(v.STAGES)
    d[0] = dict(run=RUN, world=WORLD, profiles="pneumaticcraft_8_2_24_flat_creative", version="21.1.267", models=0)
    for pos, case in zip((1, 7, 11, 15, 19, 23), v.CASES, strict=True):
        t = 20 * pos
        key = dict(case=case, id="pnc-" + case.lower())
        original = case == "BASELINE"
        current = dict(recipe=v.RECIPE, pressure=2.0 if original else 3.25, kind="tag", input=v.INPUT,
                       consume=1 if original else 2, output=v.OUTPUT, produce=1 if original else 3)
        d[pos] = dict(**key, tick=t, recipe=v.QUERIES.get(case, v.RECIPE), permit=case != "DENIED")
        d[pos + 3] = dict(**key, tick=t + 2, inventory_unchanged=True)
        if case in v.QUERIES:
            d[pos + 2] = dict(**key, exists=case != "MISSING", pressure_type=case == "DYNAMIC")
            if case == "DYNAMIC":
                d[pos + 2]["different_concrete_recipe"] = True
        else:
            d[pos + 2] = dict(**key, native=current)
        if case in v.REJECTIONS:
            receipt = dict(status=v.REJECTIONS[case], recipe="", pressure=-1, kind="", input="", consume=-1,
                           output="", produce=-1, tick=-1)
        else:
            receipt = dict(status="effective_exact", tick=t + 1, **current)
        d[pos + 1] = dict(**key, actual_program=True, api="workshop.pneumatic.pressure_recipe", calls=1, receipt=receipt)
    d[5] = dict(tick=d[4]["tick"], recipe=v.RECIPE)
    d[6] = dict(tick=d[7]["tick"], recipe=v.RECIPE, resources_changed=True, recipe_changed=True, pack_selected=True)
    d[-1] = dict(world=WORLD, body=BODY, cases=6, models=0, main_filled=0, inventory_unchanged=True)
    return "".join(json.dumps(dict(stage=stage, data=data)) + "\n" for stage, data in zip(v.STAGES, d, strict=True))


class CliRedactionTest(unittest.TestCase):
    def check_fixed_failure(self, game):
        result = subprocess.run([sys.executable, "-B", str(Path(v.__file__).resolve()), str(game), RUN],
                                capture_output=True, text=True, timeout=10, check=False)
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertEqual(result.stderr, "FAIL invalid_fixture_trace\n")

    def test_invalid_deflate_in_real_save_reader(self):
        corrupt = b"\x1f\x8b\x08\x00\x00\x00\x00\x00\x00\x03\x07" + b"\x00" * 8
        with self.assertRaises(zlib.error):
            gzip.decompress(corrupt)
        with TemporaryDirectory() as tmp:
            game = Path(tmp)
            (game / "craftai-pneumatic-pressure.jsonl").write_text(coherent_trace())
            world = game / "saves" / WORLD
            (world / "playerdata").mkdir(parents=True)
            (world / "session.lock").touch()
            (world / "level.dat").write_bytes(corrupt)
            self.check_fixed_failure(game)

    def test_depth_under_byte_limit(self):
        text = "[" * 12000 + "0" + "]" * 12000 + "\n"
        with self.assertRaises(RecursionError):
            json.loads(text)
        with TemporaryDirectory() as tmp:
            game = Path(tmp)
            (game / "craftai-pneumatic-pressure.jsonl").write_text(text)
            self.check_fixed_failure(game)


if __name__ == "__main__":
    unittest.main()
