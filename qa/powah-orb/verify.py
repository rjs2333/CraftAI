#!/usr/bin/env python3
"""Check the five native comparisons and saved orb. Never publish raw records."""
import argparse
import json
from pathlib import Path
import re
from read_native import persisted_orb

CASES = ("EMPTY", "MATCHED", "PARTIAL", "OUTPUT", "DENIED")
API = "workshop.powah.orb"
PRODUCT = "powah:crystal_nitro"
RECIPE = "powah:energizing/nitro_crystal"
BASE, SCALED, PART = (20_000_000, 10_000_000, 2_500_000)
INPUT = ("1=minecraft:nether_star=1,2=minecraft:redstone_block=1,"
         "3=minecraft:redstone_block=1,4=powah:blazing_crystal_block=1")
OUTPUT = "0=powah:crystal_nitro=16"
START = ("launch", "armed", "tool", "checked", "native_recipe",
         "armed", "tool", "checked", "armed", "tool", "checked", "native_completion",
         "armed", "tool", "checked", "armed", "tool", "checked", "saved")
FIXTURE_CODES = set("""
wrong_game_directory wrong_loader one_exact_mod_absent symlinked_save_directory existing_save
unexpected_program_cut real_program_deadline wrong_native_call wrong_native_tool wrong_lua_program_trace
missing_program_receipt native_lua_receipt_missing ambiguous_native_lua_receipt wrong_lua_api unsettled_lua_receipt
wrong_isolated_world wrong_fixture_owner wrong_stage_site native_orb_placement_failed missing_test_companion
existing_observer_policy fixture_identity_changed real_program_tick_bound read_changed_orb_or_policy
orb_not_empty_before_test missing_powah_ingredient native_input_not_inserted not_the_effective_powah_recipe
native_first_scaled_observation_mismatch native_partial_fill_failed native_cycle_did_not_produce_output
native_output_missing_before_denial wrong_powah_slot_shape denial_disclosed_native_state stale_lua_observation
lua_disagrees_with_native_progress lua_misreported_empty_or_output
""".split())
ERROR_CODES = set("""
bad_run invalid_trace_map missing_trace invalid_trace_size invalid_trace_shape invalid_native_sequence
wrong_launch wrong_live_recipe wrong_native_completion wrong_case_clock wrong_case_data wrong_live_state
invalid_native_state invalid_lua_trace wrong_lua_value wrong_lua_clock wrong_final_receipt
invalid_private_site native_world_lock_unavailable wrong_native_world native_region_unavailable
native_region_header_missing native_chunk_location_invalid native_chunk_header_missing
native_chunk_wrong_length_or_compression native_chunk_truncated native_chunk_invalid_compressed_data
wrong_native_chunk_identity wrong_saved_orb_identity wrong_saved_orb_inventory_shape
saved_orb_output_does_not_match native_world_lock_changed
""".split())


def need(ok, detail):
    if not ok:
        raise ValueError(detail)


def unique(pairs):
    obj = dict(pairs)
    need(len(obj) == len(pairs), "invalid_trace_map")
    return obj


def load(game):
    p = game / "craftai-powah-orb.jsonl"
    need(p.is_file() and not p.is_symlink(), "missing_trace")
    with p.open("rb") as f:
        trace = f.read(30_001)
    need(0 < len(trace) <= 30_000 and trace.endswith(b"\n"), "invalid_trace_size")
    rows = [json.loads(x, object_pairs_hook=unique) for x in trace.splitlines()]
    need(all(type(r) is dict and set(r) == {"stage", "data"} and type(r["stage"]) is str
             and type(r["data"]) is dict for r in rows), "invalid_trace_shape")
    return rows


def verify(game, run, rows):
    need(re.fullmatch("[a-f0-9]{16}", run), "bad_run")
    world = "craftai-powah-orb-" + run
    need(tuple(r["stage"] for r in rows) == START, "invalid_native_sequence")
    d = [r["data"] for r in rows]
    need(d[0] == dict(run=run, world=world, profiles="powah_6_2_10_flat_creative", version="21.1.267",
                      models=0), "wrong_launch")
    need(d[4].get("registered") is True and d[4] == dict(registered=True, id=RECIPE, base=BASE, scaled=SCALED,
                                                       expected=PRODUCT, count=16), "wrong_live_recipe")
    need(d[11].get("new_output") is True and d[11] == dict(output_slot=0, product=PRODUCT, count=16, new_output=True),
         "wrong_native_completion")
    last = -1
    for index, case in zip((1, 5, 8, 12, 15), CASES, strict=True):
        arm, tool, end = d[index:index+3]
        tag = dict(case=case, id="orb-" + case.lower())
        a, b = arm.get("tick"), end.get("tick")
        need(type(a) is int and type(b) is int and last < a < b < a + 600, "wrong_case_clock")
        last = b
        native = arm.get("native")
        allow = case != "DENIED"
        need(type(native) is dict and type(native.get("flag")) is bool and arm.get("permit") is allow
             and arm == dict(**tag, native=native, tick=a, permit=allow) and end.get("unchanged") is True
             and end == dict(**tag, native=native, tick=b, unchanged=True), "wrong_case_data")
        n_on = case in ("MATCHED", "PARTIAL")
        stored = PART if case == "PARTIAL" else 0
        slots = INPUT if n_on else (OUTPUT if case in ("OUTPUT", "DENIED") else "")
        need(native.get("slots") == slots and native.get("stored") == stored
             and native.get("capacity") == (SCALED if n_on else 0), "wrong_live_state")
        if n_on:
            need(native == dict(recipe=RECIPE, flag=True, stored=stored, capacity=SCALED, scaled=SCALED,
                                expected=PRODUCT, count=16, slots=slots), "invalid_native_state")
        elif case == "EMPTY":
            need(native == dict(recipe="", flag=False, stored=0, capacity=0, scaled=-1,
                                expected="", count=-1, slots=""), "invalid_native_state")
        else:
            need(native.get("recipe") in ("", RECIPE) and native.get("expected") in ("", PRODUCT)
                 and native.get("scaled") in (-1, SCALED), "invalid_native_state")
        got = tool.get("receipt")
        need(type(got) is dict and type(tool.get("calls")) is int and tool.get("actual_program") is True
             and tool == dict(**tag, api=API, calls=1, receipt=got, actual_program=True), "invalid_lua_trace")
        if not allow:
            expected = dict(status="unavailable", state="unknown", recipe="", stored=-1, required=-1, remaining=-1,
                            product="", count=-1, slots="", tick=-1)
        else:
            t = got.get("tick")
            need(type(t) is int and a <= t <= b, "wrong_lua_clock")
            if n_on:
                expected = dict(status="observed", state="matching_recipe", recipe=RECIPE, stored=stored,
                                required=SCALED, remaining=SCALED - stored, product=PRODUCT, count=16,
                                slots=slots, tick=t)
            else:
                expected = dict(status="observed", state="unconfirmed_recipe" if native["flag"] else "idle",
                                recipe="", stored=-1, required=-1, remaining=-1, product="", count=-1,
                                slots=slots, tick=t)
        need(got == expected and all(type(got[k]) is int for k in ("stored","required","remaining","count","tick")),
             "wrong_lua_value")
    final = d[-1]
    coords = final.get("private_site")
    need(final == dict(world=world, cases=5, models=0, private_site=coords), "wrong_final_receipt")
    persisted_orb(game / "saves" / world, coords)
    return dict(result="pass", mode="one_flat_creative_world", neo="21.1.267", powah="6.2.10", real_lua_calls=5,
                model_calls=0, recipe_base_fe=BASE, scaled_required_fe=SCALED, partial_stored_fe=PART,
                partial_remaining_fe=SCALED-PART, expected_separate_from_output=True, output_slot_count=16,
                revoked="withheld", native_region_and_lock_verified=True)


def diagnose(rows):
    phases = {"startup", "plant", "stage", "save", *("orb-" + c.lower() for c in CASES)}
    statuses = {"observed", "unavailable", "mod_unavailable", "version_unsupported", "adapter_unavailable"}
    for row in rows[-18:]:
        d = row["data"]
        if row["stage"] == "failed":
            phase, code = d.get("phase"), d.get("reason")
            print("fixture failure:", phase if type(phase) is str and phase in phases else "unknown",
                  code if type(code) is str and code in FIXTURE_CODES else "unclassified")
        elif row["stage"] == "tool":
            name, receipt = d.get("case"), d.get("receipt")
            status = receipt.get("status") if type(receipt) is dict else None
            if type(name) is str and name in CASES and type(status) is str and status in statuses:
                print("allowlisted Lua state:", name, status)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("game", type=Path)
    p.add_argument("run")
    p.add_argument("--diagnose", action="store_true")
    args = p.parse_args()
    rows = []
    try:
        rows = load(args.game)
        if args.diagnose:
            diagnose(rows)
        else:
            print("PASS", json.dumps(verify(args.game, args.run, rows), sort_keys=True, separators=(",", ":")))
    except Exception as exc:  # Public CLI boundary: even malformed native structures fail with a fixed code.
        diagnose(rows)
        detail = str(exc)
        raise SystemExit("FAIL " + (detail if detail in ERROR_CODES else "invalid_fixture_trace")) from None
