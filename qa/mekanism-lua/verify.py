#!/usr/bin/env python3
"""Verify a fresh real-run JSONL receipt; print an allowlisted rollup only."""
import argparse
import json
from pathlib import Path
import re

RECIPE = "mekanism:processing/lategame/antimatter_pellet/from_gas"
MISSING = "craftai_qa:deliberately_missing"
CHEMICAL = "mekanism:antimatter"
ITEM = "mekanism:pellet_antimatter"
API = "workshop.mekanism.crystallizing"
LIMIT = 20_000
PLAN = ("launch", "armed", "dispatch", "tool", "direct", "checked", "reload_begin",
        "reload_ready", "armed", "dispatch", "tool", "direct", "checked", "armed",
        "dispatch", "tool", "checked", "saved")


def need(ok, reason):
    if not ok:
        raise ValueError(reason)


def integer(value):
    return type(value) is int and value >= 0


def strict_object(pairs):
    result = dict(pairs)
    need(len(result) == len(pairs), "duplicate_json_keys")
    return result


def read(game):
    path = game / "craftai-mekanism-lua.jsonl"
    need(path.is_file() and not path.is_symlink(), "no_regular_game_witness")
    with path.open("rb") as handle:
        data = handle.read(LIMIT + 1)
    need(0 < len(data) <= LIMIT and data.endswith(b"\n"), "invalid_witness_size_or_framing")
    rows = [json.loads(line, object_pairs_hook=strict_object) for line in data.splitlines()]
    for row in rows:
        need(type(row) is dict and set(row) == {"stage", "data"}
             and type(row["stage"]) is str and type(row["data"]) is dict, "invalid_witness_envelope")
    return rows


def phase_receipt(rows, case, recipe, expected=None):
    a, dispatch, tool = rows[0:3]
    checked = rows[-1]
    call = "recipe-lua-" + case.lower()
    for row in (a, dispatch, tool, checked):
        need(row.get("case") == case and row.get("id") == call, "incorrect_case_or_call_id")
    need(a.get("recipe") == recipe and integer(a.get("tick")) and integer(checked.get("tick"))
         and a["tick"] <= checked["tick"], "invalid_recipe_or_tick_order")
    need(dispatch.get("program_tool") == "lua" and tool.get("api") == API
         and type(tool.get("calls")) is int and tool["calls"] == 1
         and tool.get("actual_program") is True, "native_program_not_attested")
    receipt = tool.get("receipt")
    if expected is None:
        need(checked.get("direct_absent") is True and receipt ==
             dict(status="missing_recipe", id="", chemical="", amount=-1, item="", count=-1, tick=-1),
             "absence_not_attested")
    else:
        amount, count = expected
        want = dict(id=RECIPE, chemical=CHEMICAL, amount=amount, item=ITEM, count=count)
        direct = rows[3]
        need(direct.get("case") == case and direct.get("id") == call and direct.get("server") == want
             and direct.get("wanted_amount") == amount and direct.get("wanted_count") == count
             and checked.get("direct_absent") is False, "independent_server_read_mismatch")
        need(type(receipt) is dict and integer(receipt.get("tick")) and a["tick"] <= receipt["tick"] <= checked["tick"]
             and receipt == dict(want, status="effective_exact", tick=receipt["tick"]), "lua_receipt_does_not_match")
    return checked["tick"]


def verify(game, run, source):
    need(re.fullmatch("[a-f0-9]{16}", run) is not None, "invalid_run_id")
    world = "craftai-mekanism-lua-" + run
    obs = [(r["stage"], r["data"]) for r in source]
    need(tuple(stage for stage, _ in obs) == PLAN, "incomplete_or_reordered_native_trace")
    data = [row for _, row in obs]
    need(data[0] == dict(run=run, world=world, version="21.1.267", models=0, entry="MineAI ToolDispatcher"),
         "wrong_test_launch")
    first = phase_receipt(data[1:6], "BASELINE", RECIPE, (1000, 1))
    begin, ready = data[6:8]
    need(begin == dict(tick=first, same_recipe=RECIPE)
         and ready.get("same_recipe") == RECIPE and integer(ready.get("tick")) and ready["tick"] > first
         and ready.get("resources_changed") is True and ready.get("recipe_identity_changed") is True
         and ready.get("pack_selected") is True and ready["tick"] <= data[8].get("tick", -1),
         "live_same_id_reload_not_attested")
    second = phase_receipt(data[8:13], "CHANGED", RECIPE, (1750, 2))
    need(second <= data[13].get("tick", -1), "negative_case_precedes_changed_case")
    phase_receipt(data[13:17], "MISSING", MISSING)
    need(data[-1] == dict(world=world, cases=3, models=0, inventory_unchanged=True), "clean_save_not_attested")
    p = game / "saves" / world / "level.dat"
    need(p.is_file() and not p.is_symlink() and 0 < p.stat().st_size < 32_000_000, "world_save_missing")
    return dict(result="pass", neo="21.1.267", mekanism_jar="10.7.19.85", native_lua_calls=3,
                baseline_amount=1000, baseline_count=1, changed_amount=1750, changed_count=2,
                missing_recipe="unknown", real_model_requests=0, clean_exit_and_save=True)


def safe_diagnostic(rows):
    allowed_phase = {"startup", "summon", "recipe-lua-baseline", "recipe-lua-changed", "recipe-lua-missing",
                     "reload", "save"}
    for row in rows:
        d = row["data"]
        if row["stage"] == "failed":
            phase, reason = d.get("phase"), d.get("reason")
            print("fixture failure:", phase if phase in allowed_phase else "unknown_phase",
                  reason if type(reason) is str and re.fullmatch("[a-z_]{1,85}", reason) else "unclassified")
        elif row["stage"] == "tool":
            v = d.get("receipt")
            if type(v) is not dict:
                continue
            status = v.get("status")
            if status in {"effective_exact", "missing_recipe", "mod_unavailable", "wrong_type",
                          "unsupported_recipe", "unavailable", "invalid_id"}:
                print("allowlisted Lua status:", status)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("game", type=Path)
    parser.add_argument("run")
    parser.add_argument("--diagnose", action="store_true")
    args = parser.parse_args()
    rows = []
    try:
        rows = read(args.game.resolve(strict=True))
        if args.diagnose:
            safe_diagnostic(rows)
            return
        result = verify(args.game.resolve(strict=True), args.run, rows)
        print("PASS", json.dumps(result, separators=(",", ":"), sort_keys=True))
    except (OSError, TypeError, ValueError) as exc:
        safe_diagnostic(rows)
        detail = str(exc)
        raise SystemExit("FAIL " + (detail if re.fullmatch("[a-z_]{1,85}", detail) else "invalid_live_receipt")) from None


if __name__ == "__main__":
    main()
