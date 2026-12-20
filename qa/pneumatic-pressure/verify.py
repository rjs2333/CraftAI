#!/usr/bin/env python3
"""Match native getter, Lua receipts and the independently saved world."""
import argparse
import json
from pathlib import Path
import re
import struct
import uuid
import zlib
from read_native import check_pressure_save

CASES = ("BASELINE","CHANGED","MISSING","WRONG_TYPE","DYNAMIC","DENIED")
RECIPE = "pneumaticcraft:pressure_chamber/compressed_iron_ingot"
INPUT, OUTPUT = "c:ingots/iron", "pneumaticcraft:ingot_iron_compressed"
PACK = "craftai-pneumatic-pressure-override"
QUERIES = {"MISSING":"craftai_qa:deliberately_missing", "WRONG_TYPE":"minecraft:crafting_table",
           "DYNAMIC":"pneumaticcraft:pressure_chamber/pressure_chamber_enchanting"}
REJECTIONS = {"MISSING":"missing_recipe","WRONG_TYPE":"wrong_recipe_type","DYNAMIC":"unsupported_recipe",
              "DENIED":"unavailable"}
BLOCK = ("armed","tool","direct","checked")
STAGES = ("launch", *BLOCK, "reload_begin", "reload_ready", *(s for _ in CASES[1:] for s in BLOCK), "saved")
CODES = set("""
bad_run duplicate_trace_field missing_trace invalid_trace_size invalid_trace_envelope incomplete_trace wrong_launch
wrong_native_mark wrong_exact_control wrong_armed_scope wrong_call_identity wrong_lua_clock wrong_lua_receipt
bad_reload_order wrong_reload_evidence wrong_save_attestation native_save_or_lock_invalid wrong_native_world_or_player
native_save_missing_reloaded_datapack native_main_inventory_mismatch native_lock_changed invalid_saved_uuid
""".split())
FIXTURE_CODES = set("""
wrong_game_directory wrong_loader one_exact_mod_absent symlinked_save_directory existing_save companion_client_bind_timeout
client_task_bind_lost unexpected_program_cut real_program_deadline wrong_native_call wrong_native_tool wrong_lua_program_trace
missing_program_receipt native_lua_receipt_missing ambiguous_native_lua_receipt wrong_lua_api unsettled_lua_receipt
wrong_isolated_world wrong_fixture_owner wrong_test_companion fixture_body_changed real_program_tick_bound
read_changed_fixture_inventory wrong_case_count reload_tick_limit reload_not_effective missing_control_present
wrong_type_control_missing dynamic_pressure_control_missing bad_negative_lua_receipt native_definition_disagrees
denial_disclosed_recipe lua_disagrees_with_native native_pressure_recipe_absent native_pressure_recipe_shape
native_selector_not_single_tag native_selector_tag_missing test_datapack_missing_or_already_loaded
""".split())

def need(ok, why):
    if not ok:
        raise ValueError(why)

def unique(items):
    result = dict(items)
    need(len(result) == len(items), "duplicate_trace_field")
    return result

def read(game):
    p = game / "craftai-pneumatic-pressure.jsonl"
    need(p.is_file() and not p.is_symlink(), "missing_trace")
    with p.open("rb") as f:
        text = f.read(32_001)
    need(0 < len(text) <= 32_000 and text.endswith(b"\n"), "invalid_trace_size")
    rows = [json.loads(line, object_pairs_hook=unique) for line in text.splitlines()]
    need(all(type(r) is dict and set(r) == {"stage","data"} and type(r["data"]) is dict
             and type(r["stage"]) is str for r in rows), "invalid_trace_envelope")
    return rows

def verify(game, run, rows):
    need(re.fullmatch("[a-f0-9]{16}", run), "bad_run")
    world = "craftai-pneumatic-pressure-" + run
    need(tuple(r["stage"] for r in rows) == STAGES, "incomplete_trace")
    d = [r["data"] for r in rows]
    need(d[0] == dict(run=run, world=world, profiles="pneumaticcraft_8_2_24_flat_creative",
                      version="21.1.267", models=0), "wrong_launch")
    last = -1
    for pos, case in zip([1,7,11,15,19,23], CASES, strict=True):
        armed, tool, direct, checked = d[pos:pos+4]
        tag = dict(case=case, id="pnc-" + case.lower())
        a, z = armed.get("tick"), checked.get("tick")
        permit = case != "DENIED"
        need(type(a) is int and type(z) is int and last < a < z < a + 600 and armed.get("permit") is permit
             and armed == dict(**tag, tick=a, recipe=QUERIES.get(case,RECIPE), permit=permit), "wrong_armed_scope")
        last = z
        need(checked.get("inventory_unchanged") is True
             and checked == dict(**tag, tick=z, inventory_unchanged=True), "wrong_call_identity")
        r = tool.get("receipt")
        need(tool.get("actual_program") is True and type(tool.get("calls")) is int and type(r) is dict
             and tool == dict(**tag, actual_program=True, api="workshop.pneumatic.pressure_recipe", calls=1, receipt=r),
             "wrong_call_identity")
        original = case == "BASELINE"
        native = dict(recipe=RECIPE, pressure=2.0 if original else 3.25, kind="tag",
                      input=INPUT, consume=1 if original else 2, output=OUTPUT, produce=1 if original else 3)
        if case in QUERIES:
            direct_need = dict(**tag, exists=case != "MISSING", pressure_type=case == "DYNAMIC")
            if case == "DYNAMIC":
                direct_need["different_concrete_recipe"] = True
            need(direct == direct_need and all(direct[k] is v for k,v in direct_need.items() if type(v) is bool),
                 "wrong_exact_control")
        else:
            need(direct == dict(**tag,native=native), "wrong_native_mark")
        if case in REJECTIONS:
            want = dict(status=REJECTIONS[case], recipe="", pressure=-1, kind="", input="", consume=-1,
                        output="", produce=-1, tick=-1)
        else:
            t = r.get("tick")
            need(type(t) is int and a <= t <= z, "wrong_lua_clock")
            want = dict(status="effective_exact", tick=t, **native)
        need(r == want and all(type(r[k]) is int for k in ("consume","produce","tick"))
             and type(r["pressure"]) in (int,float), "wrong_lua_receipt")
    begin, after = d[5:7]
    need(begin == dict(tick=d[4]["tick"], recipe=RECIPE) and after.get("tick") == d[7]["tick"]
         and begin["tick"] < after["tick"] < begin["tick"] + 500, "bad_reload_order")
    need(after == dict(tick=d[7]["tick"], recipe=RECIPE, resources_changed=True, recipe_changed=True,
                       pack_selected=True) and all(after[k] is True for k in ("resources_changed","recipe_changed","pack_selected")),
         "wrong_reload_evidence")
    end = d[-1]
    body, slots = end.get("body"), end.get("main_filled")
    need(type(body) is str and re.fullmatch("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}", body), "invalid_saved_uuid")
    need(type(slots) is int and 0 <= slots <= 36 and end.get("inventory_unchanged") is True
         and end == dict(body=body, world=world, cases=6, models=0, main_filled=slots, inventory_unchanged=True),
         "wrong_save_attestation")
    check_pressure_save(game / "saves" / world, uuid.UUID(body), slots, PACK)
    return dict(result="pass", neo="21.1.267", pneumaticcraft="8.2.24", one_flat_world=True, real_lua_calls=6,
                model_calls=0, same_id_reload=True, original_declared_bar=2.0, reloaded_declared_bar=3.25,
                original_input_output=[1,1], reloaded_input_output=[2,3], missing="withheld",
                non_pressure_type="withheld", dynamic_pressure="withheld", revoked="withheld",
                actual_pressure_or_production=False, independently_saved_companion_and_pack=True)

def diagnose(rows):
    statuses = set(REJECTIONS.values()) | {"effective_exact","mod_unavailable","version_unsupported","adapter_unavailable","invalid_id"}
    phases = {"startup","bind","reload","save",*("pnc-"+c.lower() for c in CASES)}
    for row in rows[-25:]:
        d = row["data"]
        if row["stage"] == "failed":
            p, c = d.get("phase"), d.get("reason")
            print("fixture failure:", p if type(p) is str and p in phases else "unknown",
                  c if type(c) is str and c in FIXTURE_CODES else "unclassified")
        elif row["stage"] == "tool":
            case, r = d.get("case"), d.get("receipt")
            status = r.get("status") if type(r) is dict else None
            if type(case) is str and case in CASES and type(status) is str and status in statuses:
                print("allowlisted Lua status:", case, status)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("game", type=Path)
    parser.add_argument("run")
    parser.add_argument("--diagnose", action="store_true")
    args = parser.parse_args()
    rows = []
    try:
        rows = read(args.game)
        if args.diagnose:
            diagnose(rows)
        else:
            print("PASS", json.dumps(verify(args.game, args.run, rows), sort_keys=True, separators=(",",":")))
    except (zlib.error, RecursionError):
        raise SystemExit("FAIL invalid_fixture_trace") from None
    except (OSError, ValueError, TypeError, KeyError, EOFError, struct.error, OverflowError) as exc:
        diagnose(rows)
        text = str(exc)
        raise SystemExit("FAIL " + (text if text in CODES else "invalid_fixture_trace")) from None
