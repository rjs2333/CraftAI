#!/usr/bin/env python3
"""Verify the exact native test trace, without publishing the save or original logs."""
import argparse
import json
from pathlib import Path
import re

PLAN = ("launch", "built", "armed", "dispatch", "tool", "direct", "checked", "member_broken",
        "armed", "dispatch", "tool", "direct", "checked", "controller_replaced",
        "armed", "dispatch", "tool", "direct", "checked", "saved")
API = "workshop.runic.altar"
ALTAR = "modern_industrialization:star_altar"
MEMBER = "forbidden_arcanus:polished_darkstone"
FILLED = [{"id": "essence", "amount": 35} for _ in range(4)]
ROLES = {f"modern_industrialization:{name}": 11 for name in ("energy_input", "item_input", "item_output")}


def need(ok, error):
    if not ok:
        raise ValueError(error)


def natural(v):
    return type(v) is int and v >= 0


def object_pairs(pairs):
    result = dict(pairs)
    need(len(result) == len(pairs), "duplicate_json_keys")
    return result


def read(game):
    f = game / "craftai-runic-altar.jsonl"
    need(f.is_file() and not f.is_symlink() and 0 < f.stat().st_size <= 20_000, "no_valid_fixture_trace")
    with f.open("rb") as reader:
        payload = reader.read(20_001)
    need(len(payload) <= 20_000 and payload.endswith(b"\n"), "trace_not_bounded_or_framed")
    rows = [json.loads(line, object_pairs_hook=object_pairs) for line in payload.splitlines()]
    need(all(type(row) is dict and set(row) == {"stage", "data"} and type(row["stage"]) is str
             and type(row["data"]) is dict for row in rows), "invalid_evidence_envelope")
    return rows


def receipt(rows, mode):
    a, d, t = rows[:3]
    c = rows[-1]
    call_id = "altar-lua-" + mode.lower()
    need(all(row.get("case") == mode and row.get("id") == call_id for row in rows)
         and d.get("program_tool") == "lua" and t.get("api") == API and t.get("actual_program") is True
         and type(t.get("calls")) is int and t["calls"] == 1, "native_call_not_bound")
    r = t.get("receipt")
    diff = mode == "WRONG_ID"
    need(c.get("wrong_identity") is diff and natural(a.get("tick")) and natural(c.get("tick"))
         and a["tick"] <= c["tick"] and type(r) is dict, "wrong_phase_or_tick")
    need(a["tick"] < c["tick"] < a["tick"] + 600
         and type(a.get("stable_formed_ticks")) is int
         and a["stable_formed_ticks"] == (160 if mode == "FORMED" else 0), "bad_native_phase_window")
    direct = rows[3]
    common = dict(case=mode, id=call_id, tick=c["tick"], loaded=True)
    if diff:
        need(direct.get("loaded") is True and direct.get("same_position") is True
             and direct.get("block_entity") is False
             and direct == dict(**common, same_position=True, block="minecraft:stone", block_entity=False),
             "wrong_identity_not_natively_attested")
        expected = dict(status="unavailable", block="", shape="unknown", ports="unavailable", cells=-1,
                        energy=-1, input=-1, output=-1, tick=-1)
    else:
        formed = mode == "FORMED"
        need(direct.get("formed") is formed and direct.get("loaded") is True
             and direct.get("same_controller") is True
             and type(direct.get("installed_hatches")) is int
             and direct == dict(**common, formed=formed, eligible_cells=11, roles=ROLES,
                                installed_hatches=0, native_obelisk_triplets=8, same_controller=True, filled=FILLED),
             "live_shape_or_template_disagrees")
        need(natural(r.get("tick")) and a["tick"] <= r["tick"] <= c["tick"], "receipt_not_current")
        expected = dict(status="observed", block=ALTAR, shape="formed_reported" if formed else "unformed_reported",
                        ports="template_only", cells=11, energy=11, input=11, output=11, tick=r["tick"])
    need(r == expected, "native_lua_receipt_disagrees")
    return c["tick"]


def verify(game, run, source):
    need(re.fullmatch("[a-f0-9]{16}", run) is not None, "invalid_run_id")
    world = "craftai-runic-altar-" + run
    need(tuple(r["stage"] for r in source) == PLAN, "incomplete_or_reordered_native_trace")
    v = [r["data"] for r in source]
    need(v[0] == dict(run=run, world=world, version="21.1.267", profiles="original_atm_8_7_altar_slice", models=0,
                      fixture="native_filled_jars_v1"),
         "wrong_pinned_world")
    build = v[1]
    seed, count = build.get("tick"), build.get("members_placed")
    need(build.get("native_builder") is True and natural(count) and 500 <= count <= 1800
         and natural(seed) and build == dict(members_placed=count, native_builder=True, installed_hatches=0,
                                             native_obelisk_triplets=8, filled=FILLED, tick=seed),
         "original_structure_not_attested")
    first = receipt(v[2:7], "FORMED")
    need(160 <= v[2]["tick"] - seed <= 260, "formed_precondition_out_of_window")
    need(v[7].get("same_controller") is True and v[7].get("port_eligible") is False
         and v[7].get("column_or_jar") is False
         and v[7] == dict(changed_members=1, tick=first, same_controller=True, member=MEMBER,
                           port_eligible=False, column_or_jar=False)
         and 0 < v[8].get("tick", -1) - first < 300, "single_member_change_not_attested")
    second = receipt(v[8:13], "BROKEN")
    need(v[13].get("same_position") is True
         and v[13] == dict(same_position=True, new_id="minecraft:stone", tick=second)
         and v[14].get("tick", -1) == second + 1, "controller_replacement_not_attested")
    receipt(v[14:19], "WRONG_ID")
    need(v[19] == dict(world=world, cases=3, models=0), "clean_save_not_attested")
    save = game / "saves" / world / "level.dat"
    need(save.is_file() and not save.is_symlink() and 0 < save.stat().st_size < 32_000_000, "world_save_missing")
    return dict(result="pass", neo="21.1.267", mi="2.5.14", scope="official_atm10_8_7_altar_slice",
                real_model_calls=0, native_lua_calls=3, formed=True, unformed_after_one_block=True,
                wrong_identity="withheld", eligible_template_cells=11, installed_port_blocks=0, native_obelisk_triplets=8,
                filled_jars=4, aureal_per_jar=35, stable_formed_ticks_before_lua=160, clean_exit_and_save=True)


def diagnose(rows):
    phases = {"startup", "build", "altar-lua-formed", "break", "altar-lua-broken", "replace", "altar-lua-wrong_id", "save"}
    statuses = {"observed", "unavailable", "mod_unavailable", "version_unsupported", "adapter_unavailable"}
    for row in rows:
        d = row["data"]
        if row["stage"] == "failed":
            phase, reason = d.get("phase"), d.get("reason")
            print("fixture failure:", phase if phase in phases else "unknown_phase",
                  reason if type(reason) is str and re.fullmatch("[a-z_]{1,85}", reason) else "unclassified")
        elif row["stage"] == "shape_gate":
            # Explicit allowlist: never echo coordinates, paths, logs, or arbitrary source strings.
            keys = ("controller_loaded", "same_controller", "expected_formed", "native_formed")
            ok_case = d.get("case") in {"FORMED", "BROKEN"}
            if ok_case and all(type(d.get(k)) is bool for k in keys):
                out = {k: d[k] for k in keys}
                out["case"] = d["case"]
                for k in ("installed_hatches", "lua_cells", "native_obelisk_triplets"):
                    value = d.get(k)
                    if type(value) is int and -1 <= value <= 1800:
                        out[k] = value
                for k, allowed in (("lua_status", statuses),
                                   ("lua_shape", {"formed_reported", "unformed_reported", "unknown"}),
                                   ("lua_ports", {"template_only", "unavailable"})):
                    value = d.get(k)
                    if isinstance(value, str) and value in allowed:
                        out[k] = value
                arm, lua, check = (d.get(k) for k in ("armed_tick", "receipt_tick", "check_tick"))
                if natural(arm) and natural(check) and 0 <= check - arm <= 600:
                    out["ticks_from_arm"] = check - arm
                    out["receipt_tick_in_window"] = natural(lua) and arm <= lua <= check
                print("allowlisted shape gate:", json.dumps(out, separators=(",", ":"), sort_keys=True))
        elif row["stage"] == "tool":
            r = d.get("receipt")
            if isinstance(r, dict) and r.get("status") in statuses:
                print("allowlisted Lua status:", r["status"])


def main():
    p = argparse.ArgumentParser()
    p.add_argument("game", type=Path)
    p.add_argument("run")
    p.add_argument("--diagnose", action="store_true")
    a = p.parse_args()
    rows = []
    try:
        rows = read(a.game.resolve(strict=True))
        if a.diagnose:
            diagnose(rows)
        else:
            print("PASS", json.dumps(verify(a.game.resolve(strict=True), a.run, rows),
                                     sort_keys=True, separators=(",", ":")))
    except (OSError, TypeError, ValueError) as exc:
        diagnose(rows)
        detail = str(exc)
        raise SystemExit("FAIL " + (detail if re.fullmatch("[a-z_]{1,85}", detail) else "invalid_live_receipt")) from None


if __name__ == "__main__":
    main()
