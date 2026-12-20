#!/usr/bin/env python3
"""Match real Lua receipts with the independent native slots. Never print a raw log."""
import argparse
import json
from pathlib import Path
import re
import uuid

from read_native import check_final_save

CASES = ("MIXED", "EMPTY", "DENIED")
STAGES = ("launch", "native_product", *(s for _ in CASES for s in ("armed", "tool", "checked")), "saved")
API = "workshop.atm.awakened_alloy"
ALLOY = "allthemodium:unobtainium_vibranium_alloy_block"
TYPE = "modern_industrialization:star_altar"
SIZE = 20_000


def need(ok, error):
    if not ok:
        raise ValueError(error)


def natural(value):
    return type(value) is int and 0 <= value < 10_000_000


def unique(pairs):
    val = dict(pairs)
    need(len(val) == len(pairs), "duplicate_json_key")
    return val


def load(game):
    path = game / "craftai-awakened-alloy.jsonl"
    need(path.is_file() and not path.is_symlink(), "no_fixture_trace")
    with path.open("rb") as source:
        text = source.read(SIZE + 1)
    need(0 < len(text) <= SIZE and text.endswith(b"\n"), "invalid_trace_size")
    rows = [json.loads(line, object_pairs_hook=unique) for line in text.splitlines()]
    need(all(type(row) is dict and set(row) == {"stage", "data"}
             and type(row["stage"]) is str and type(row["data"]) is dict for row in rows), "invalid_trace_shape")
    return rows


def verify(game, run, rows):
    need(re.fullmatch("[a-f0-9]{16}", run) is not None, "bad_run")
    world = "craftai-awakened-alloy-" + run
    need(tuple(row["stage"] for row in rows) == STAGES, "incomplete_or_reordered_trace")
    data = [row["data"] for row in rows]
    need(data[0] == dict(run=run, world=world, version="21.1.267",
                         profiles="original_atm_8_7_single_awakening_recipe", models=0), "wrong_world")
    n = data[1]
    need(n.get("actual_recipe_manager") is True and n.get("has_name") is True
         and n == dict(recipe_type=TYPE, registered_id=ALLOY, actual_recipe_manager=True, matches=1,
                       output_count=1, unbreaking=1, has_name=True), "no_unique_original_recipe_product")
    selected = data[-1].get("body")
    need(type(selected) is str and re.fullmatch("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}", selected) is not None,
         "invalid_private_body_identity")
    previous = -1
    for index, case in enumerate(CASES):
        a, t, c = data[2 + 3 * index:5 + 3 * index]
        stem = dict(case=case, id="alloy-" + case.lower())
        allowed = case != "DENIED"
        slots = [0, 0, 0] if case == "EMPTY" else [7, 1, 9]
        at, checked = a.get("tick"), c.get("tick")
        need(natural(at) and natural(checked) and previous < at < checked < at + 600, "not_current_round")
        previous = checked
        need(a.get("permission") is allowed
             and a == dict(**stem, tick=at, permission=allowed, native_slots=slots, body=selected), "wrong_fixture_inventory")
        need(c.get("bag_unchanged") is True and c.get("no_history") is True
             and c == dict(**stem, tick=checked, native_slots=slots, bag_unchanged=True, no_history=True),
             "read_only_not_proved")
        r = t.get("receipt")
        need(t.get("actual_program") is True and type(t.get("calls")) is int and type(r) is dict and
             t == dict(**stem, api=API, calls=1, receipt=r, actual_program=True), "no_real_lua_call_receipt")
        if allowed:
            need(r.get("status") == "observed", "lua_not_observed")
            tick = r.get("tick")
            need(natural(tick) and at <= tick <= checked, "not_a_fresh_observation")
            expected = dict(status="observed", ordinary=slots[0], awakened=slots[1], other=slots[2],
                            target=2, gap=2 - slots[1], tick=tick)
        else:
            expected = dict(status="unavailable", ordinary=-1, awakened=-1, other=-1, target=2, gap=-1, tick=-1)
        need(r == expected and all(type(r[k]) is int for k in ("ordinary", "awakened", "other", "target", "gap", "tick")),
             "lua_receipt_differs_from_native_slots")
    need(data[-1] == dict(world=world, cases=3, models=0, body=selected), "no_clean_save")
    save = game / "saves" / world
    check_final_save(save, uuid.UUID(selected))
    return dict(result="pass", transform="isolated_original_atm10_8_7_awakening_recipe",
                mc="1.21.1", neo="21.1.267", actual_recipe_output=True, ordinary=7, exact_awakened=1,
                non_exact=9, mixed_gap=1, empty_gap=2, denied="withheld", native_lua_calls=3,
                no_history_or_inventory_mutation=True, real_model_calls=0,
                same_native_companion_nbt_and_lock=True, clean_save_and_exit=True)


# Never let a path, UUID, arbitrary exception message or malformed value reach stdout.
ERROR_CODES = {
    "bad_run", "duplicate_json_key", "no_fixture_trace", "invalid_trace_size", "invalid_trace_shape",
    "incomplete_or_reordered_trace", "wrong_world", "no_unique_original_recipe_product",
    "invalid_private_body_identity", "not_current_round", "wrong_fixture_inventory", "read_only_not_proved",
    "no_real_lua_call_receipt", "lua_not_observed", "not_a_fresh_observation", "lua_receipt_differs_from_native_slots", "no_clean_save",
    "native_world_lock_unavailable", "wrong_native_companion", "wrong_native_save_slots", "wrong_native_save_contents",
    "bad_saved_component_maps", "wrong_saved_exact_components", "native_saved_negative_components_changed",
    "native_world_lock_changed",
}
JAVA_CODES = {
    "unclassified_game_error", "wrong_game_directory", "wrong_loader", "one_exact_mod_absent", "symlinked_save_directory",
    "existing_save", "wrong_native_call", "wrong_native_tool", "wrong_lua_program_trace", "missing_program_receipt",
    "native_lua_receipt_missing", "ambiguous_native_lua_receipt", "wrong_lua_api", "unsettled_lua_receipt",
    "wrong_isolated_world", "wrong_fixture_owner", "wrong_test_companion", "existing_observer_policy",
    "fixture_body_changed", "unexpected_history_before", "real_program_tick_bound", "native_bag_slot_count_changed",
    "native_bag_changed_after_read", "read_changed_policy_or_history", "denial_leaked_stock", "stale_lua_observation",
    "native_lua_receipt_mismatch", "alloy_not_registered", "wrong_loaded_awakening_recipe", "wrong_loaded_base_input",
    "wrong_live_recipe_product", "expected_unique_original_awakening_product", "native_negative_is_not_distinct",
    "unexpected_inventory_shape", "wrong_fixture_allocation", "native_slot_identity_mismatch", "real_program_deadline",
    "unexpected_program_cut", "wrong_companion_spawn_site",
    "companion_client_bind_timeout", "client_task_bind_lost", "observation_changed_held_slot",
    "lua_signature_unavailable", "lua_item_unavailable", "lua_scope_unavailable", "lua_unknown_status",
}


def diagnostic(rows):
    cases = set(CASES)
    phases = {"startup", "recipe", "seed", "save", "alloy-mixed", "alloy-empty", "alloy-denied"}
    for row in rows[-12:]:
        d = row["data"]
        if row["stage"] == "failed":
            phase, reason = d.get("phase"), d.get("reason")
            print("fixture failure:", phase if type(phase) is str and phase in phases else "unknown",
                  reason if type(reason) is str and reason in JAVA_CODES else "unclassified")
        elif row["stage"] == "tool" and type(d.get("case")) is str and d["case"] in cases:
            view = d.get("receipt")
            if type(view) is dict and type(view.get("status")) is str and view["status"] in {"observed", "unavailable", "item_unavailable", "signature_unavailable"}:
                counts = {k: view[k] for k in ("ordinary", "awakened", "other", "target", "gap")
                          if type(view.get(k)) is int and -1 <= view[k] <= 2304}
                print("safe Lua status:", d["case"], view["status"], json.dumps(counts, sort_keys=True))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("game", type=Path)
    p.add_argument("run")
    p.add_argument("--diagnose", action="store_true")
    args = p.parse_args()
    rows = []
    try:
        rows = load(args.game)
        if args.diagnose:
            diagnostic(rows)
        else:
            print("PASS", json.dumps(verify(args.game, args.run, rows), sort_keys=True, separators=(",", ":")))
    except Exception as exc:  # At the public CLI boundary, never emit a raw Python traceback.
        diagnostic(rows)
        detail = str(exc)
        raise SystemExit("FAIL " + (detail if detail in ERROR_CODES else "invalid_fixture_trace")) from None


if __name__ == "__main__":
    main()
