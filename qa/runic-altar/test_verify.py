"""Verifier-only regression; no fixture or Minecraft is run by this module."""
from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from verify import ALTAR, API, FILLED, MEMBER, PLAN, ROLES, verify

RUN = "1234567890abcdef"
WORLD = "craftai-runic-altar-" + RUN


def staged():
    def call(mode, arm, result):
        key = f"altar-lua-{mode.lower()}"
        common = dict(case=mode, id=key)
        wrong = mode == "WRONG_ID"
        listed = dict(ports="unavailable", cells=-1, energy=-1, input=-1, output=-1, tick=-1) if wrong else dict(
            ports="template_only", cells=11, energy=11, input=11, output=11, tick=arm + 1)
        receipt = dict(status="unavailable" if wrong else "observed", block="" if wrong else ALTAR,
                       shape={"WRONG_ID": "unknown", "FORMED": "formed_reported",
                              "BROKEN": "unformed_reported"}[mode], **listed)
        native = dict(same_position=True, block="minecraft:stone", block_entity=False) if wrong else dict(
            formed=mode == "FORMED", eligible_cells=11, roles=ROLES, installed_hatches=0,
            native_obelisk_triplets=8, same_controller=True, filled=FILLED)
        return (dict(**common, tick=arm, stable_formed_ticks=160 if mode == "FORMED" else 0),
                dict(**common, program_tool="lua"), dict(**common, api=API, calls=1, actual_program=True, receipt=receipt),
                dict(**common, tick=result, loaded=True, **native), dict(**common, tick=result, wrong_identity=wrong))

    evidence = [dict(run=RUN, world=WORLD, version="21.1.267", profiles="original_atm_8_7_altar_slice",
                     models=0, fixture="native_filled_jars_v1"),
                dict(members_placed=754, native_builder=True, installed_hatches=0, native_obelisk_triplets=8,
                     filled=FILLED, tick=5),
                *call("FORMED", 168, 170),
                dict(changed_members=1, tick=170, same_controller=True, member=MEMBER, port_eligible=False,
                     column_or_jar=False),
                *call("BROKEN", 181, 183),
                dict(same_position=True, new_id="minecraft:stone", tick=183),
                *call("WRONG_ID", 184, 186),
                dict(world=WORLD, cases=3, models=0)]
    return [dict(stage=stage, data=deepcopy(data)) for stage, data in zip(PLAN, evidence, strict=True)]


class ResultVerifierTest(unittest.TestCase):
    def test_accepts_bounded_test_shape_and_rejects_disagreements(self):
        with TemporaryDirectory() as scratch:
            game = Path(scratch)
            save = game / "saves" / WORLD / "level.dat"
            save.parent.mkdir(parents=True)
            save.write_bytes(b"verifier-only file for a synthetic trace")
            self.assertEqual(verify(game, RUN, staged())["native_lua_calls"], 3)
            for path, value in (
                ((0, "models"), 1), ((2, "stable_formed_ticks"), 159),
                ((5, "formed"), False), ((5, "installed_hatches"), 11),
                ((5, "filled", 0, "amount"), 0), ((7, "port_eligible"), True),
                ((11, "formed"), True), ((11, "same_controller"), False),
                ((10, "receipt", "tick"), 180), ((17, "block_entity"), True),
                ((16, "receipt", "block"), "minecraft:stone"), ((17, "same_position"), False),
            ):
                cases = staged()
                with self.subTest(path=path), self.assertRaises(ValueError):
                    selected = cases[path[0]]["data"]
                    for index in path[1:-1]:
                        selected = selected[index]
                    selected[path[-1]] = value
                    verify(game, RUN, cases)


if __name__ == "__main__":
    unittest.main()
