#!/usr/bin/env python3
"""Verify a bounded, uninterrupted native qualification trace; never echo raw logs."""
import argparse
import json
from pathlib import Path
import re

WINDOW, LIMIT = 160, 140_000
EMPTY = {"id": "essence", "amount": 0}
PLAIN = {"id": "plain", "amount": 0}
FILLED = [{"id": "essence", "amount": 35} for _ in range(4)]


def need(ok, reason):
    if not ok:
        raise ValueError(reason)


def unique(pairs):
    result = dict(pairs)
    need(len(result) == len(pairs), "duplicate_evidence_key")
    return result


def read(game):
    f = game / "craftai-mi-native-qualification.jsonl"
    need(f.is_file() and not f.is_symlink(), "no_native_trace")
    with f.open("rb") as r:
        b = r.read(LIMIT + 1)
    need(0 < len(b) <= LIMIT and b.endswith(b"\n"), "invalid_trace_size")
    rows = [json.loads(line, object_pairs_hook=unique) for line in b.splitlines()]
    need(len(rows) <= 263 and all(type(v) is dict and set(v) == {"stage", "data"}
                                    and type(v["stage"]) is str and type(v["data"]) is dict for v in rows),
         "invalid_trace_envelope")
    return rows


def verify(game, run, rows):
    need(re.fullmatch("[a-f0-9]{16}", run) is not None, "invalid_run_id")
    world = "craftai-mi-native-qualification-" + run
    names = [r["stage"] for r in rows]
    need(names[:2] == ["launch", "seeded"] and names[-1:] == ["saved"]
         and WINDOW <= len(rows) - 3 <= 260 and all(n == "tick" for n in names[2:-1]), "incomplete_trace")
    launch, seed = (r["data"] for r in rows[:2])
    need(launch.get("lua") is False and launch.get("models") is False
         and launch == dict(run=run, world=world, version="21.1.267",
                            scope="original_atm_8_7_altar_slice", lua=False, models=False), "wrong_test_scope")
    tick0 = seed.get("tick")
    need(type(tick0) is int and 0 <= tick0 <= 10_000_000
         and seed == dict(tick=tick0, filled=FILLED, control=EMPTY, native_fill_calls=4,
                          obelisk_triplets=8, actual_installed_ports=0), "bad_seed_controls")
    high, converted = 0, None
    last = tick0
    for r in rows[2:-1]:
        v = r["data"]
        last += 1
        need(set(v) == {"tick", "formed", "chunks_known", "same_controller", "filled", "control"}
             and type(v["tick"]) is int and v["tick"] == last and v["chunks_known"] is True
             and v["same_controller"] is True and type(v["formed"]) is bool, "native_tick_or_identity_gap")
        need(v["filled"] == FILLED, "filled_native_component_changed")
        if v["control"] == PLAIN:
            if converted is None:
                need(last - tick0 <= 20, "empty_control_converted_too_late")
                converted = last
        else:
            need(converted is None and v["control"] == EMPTY and last - tick0 <= 20, "wrong_empty_control_state")
        if v["formed"]:
            high += 1
        else:
            need(high == 0 and last - tick0 <= 100, "formation_lost_or_not_qualified")
    need(high == WINDOW and converted is not None, "no_continuous_window_or_control_conversion")
    need(rows[-1]["data"] == dict(world=world, end_tick=last, consecutive_formed=WINDOW,
                                  control_converted=True, obelisk_triplets=8, actual_installed_ports=0),
         "qualified_save_not_attested")
    p = game / "saves" / world / "level.dat"
    need(p.is_file() and not p.is_symlink() and 0 < p.stat().st_size < 32_000_000, "qualified_save_file_missing")
    return dict(result="pass", scope="original_atm_8_7_altar_slice", neo="21.1.267", mi="2.5.14",
                native_formed_ticks=high, qualified_filled_jars=4, aureal_amount_per_jar=35,
                empty_control_conversion_tick_delta=converted - tick0, installed_port_blocks=0,
                clean_exit_and_save=True, lua_calls=0, model_calls=0)


def safe_diagnostic(rows):
    samples = [r["data"] for r in rows if r["stage"] == "tick"]
    if samples:
        last = samples[-1]
        out = {k: last[k] for k in ("formed", "chunks_known", "same_controller") if type(last.get(k)) is bool}
        if type(last.get("filled")) is list and len(last["filled"]) == 4:
            for k, values in (("filled", last["filled"]), ("control", [last.get("control")])):
                out[k] = {str(i): {"id": v["id"], "amount": v["amount"]} for i, v in enumerate(values)
                          if type(v) is dict and v.get("id") in ("essence", "plain", "unknown")
                          and type(v.get("amount")) is int and -1 <= v["amount"] <= 10_000}
        out["sample_count"] = len(samples)
        print("allowlisted last native sample:", json.dumps(out, sort_keys=True, separators=(",", ":")))
    for row in rows:
        if row["stage"] == "failed":
            phase, reason = row["data"].get("phase"), row["data"].get("reason")
            print("fixture failure:", phase if phase in ("startup", "stage", "qualification", "save") else "unknown",
                  reason if type(reason) is str and re.fullmatch("[a-z_]{1,85}", reason) else "unclassified")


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
            safe_diagnostic(rows)
        else:
            print("PASS", json.dumps(verify(a.game.resolve(strict=True), a.run, rows),
                                     sort_keys=True, separators=(",", ":")))
    except (OSError, TypeError, ValueError) as exc:
        safe_diagnostic(rows)
        detail = str(exc)
        raise SystemExit("FAIL " + (detail if re.fullmatch("[a-z_]{1,85}", detail) else "invalid_native_receipt")) from None


if __name__ == "__main__":
    main()
