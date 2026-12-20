#!/usr/bin/env python3
"""Independently read the native save, never infer saved items from fixture stdout."""
import argparse
import ctypes
import fcntl
import gzip
import hashlib
import io
import json
import os
from pathlib import Path
import re
import struct
import uuid

LIMIT = 16 * 1024 * 1024


def need(ok, why):
    if not ok:
        raise ValueError(why)


def unique_json(pairs):
    result = dict(pairs)
    need(len(result) == len(pairs), "duplicate evidence field")
    return result


def nbt(path):
    need(path.is_file() and not path.is_symlink(), "not an exact native save file")
    with gzip.open(path) as compressed:
        raw = compressed.read(LIMIT + 1)
    need(len(raw) <= LIMIT, "native save too large")
    stream = io.BytesIO(raw)

    def read(count):
        data = stream.read(count)
        need(len(data) == count, "truncated native save")
        return data

    def unpack(fmt):
        return struct.unpack(">" + fmt, read(struct.calcsize(">" + fmt)))[0]

    def string():
        return read(unpack("H")).decode("utf-8")

    def length():
        size = unpack("i")
        need(0 <= size <= 200_000, "oversized NBT collection")
        return size

    def item(code, depth=0):
        need(depth <= 32, "native save too deep")
        if 1 <= code <= 6:
            return unpack("bhiqfd"[code - 1])
        if code == 7:
            return read(length())
        if code == 8:
            return string()
        if code == 9:
            kind, size = unpack("B"), length()
            return [item(kind, depth + 1) for _ in range(size)]
        if code == 10:
            result = {}
            while child := unpack("B"):
                key = string()
                need(key not in result, "duplicate NBT key")
                result[key] = item(child, depth + 1)
            return result
        if code in (11, 12):
            return [unpack("i" if code == 11 else "q") for _ in range(length())]
        raise ValueError("unsupported or invalid NBT tag")

    need(unpack("B") == 10, "unexpected NBT root")
    string()
    data = item(10)
    need(not stream.read(1), "unparsed trailing NBT data")
    return data


class Flock(ctypes.Structure):
    _fields_ = [("type", ctypes.c_short), ("whence", ctypes.c_short),
                ("start", ctypes.c_long), ("length", ctypes.c_long), ("pid", ctypes.c_int)]


def not_locked(path):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
    try:
        query = Flock(fcntl.F_WRLCK, os.SEEK_SET, 0, 0, 0)
        return Flock.from_buffer_copy(fcntl.fcntl(fd, fcntl.F_GETLK, bytes(query))).type == fcntl.F_UNLCK
    finally:
        os.close(fd)


def saved_counts(world, expected_uuid, product, *, snapshot=False):
    need(world.is_dir() and not world.is_symlink() and (snapshot or not_locked(world / "session.lock")),
         "native world still active or invalid")
    player = world / "playerdata" / (str(expected_uuid) + ".dat")
    need(not player.parent.is_symlink(), "symlinked player save directory")
    level = nbt(world / "level.dat")["Data"]
    body = nbt(player)
    need(level["GameType"] == 0 and not level["allowCommands"] and level["LevelName"] == world.name
         and body["playerGameType"] == 0 and body["Dimension"] == "minecraft:overworld",
         "not the requested survival overworld")
    need(uuid.UUID(bytes=struct.pack(">4i", *body["UUID"])) == expected_uuid, "native NBT UUID mismatch")
    current = sum(item["count"] for item in body["Inventory"] if item["id"] == product)
    need(snapshot or not_locked(world / "session.lock"), "native world lock changed during readback")
    return current


def verify_case(rows, run, product, expected, epochs, *, input_id="minecraft:iron_ore", yields=None):
    kinds = ["recipe", "before", "insert", "after", "delivery", "decision", "saved"]
    need([entry["type"] for entry in rows] == kinds, "incomplete actual fixture receipts")
    recipe, before, insert, after, delivery, decision, saved = (entry["receipt"] for entry in rows)
    bodies = (recipe, before, insert, after, delivery)
    scopes = [r["stamp"]["scope"] for r in bodies]
    need(all(scope == scopes[0] for scope in scopes) and scopes[0]["launch"] == run
         and scopes[0]["recipient"] == saved["body"], "split receipt, run or recipient")
    ticks = [r["stamp"]["tick"] for r in bodies]
    need(all(type(tick) is int and tick >= 0 for tick in ticks)
         and sorted(set(ticks)) == ticks and len(ticks) == 5, "backdated or repeated evidence")
    need(all(r["stamp"]["recipeEpoch"] == epochs for r in bodies), "wrong recipe reload epoch")
    state, comparison, expected_count = expected
    need(decision == {"state":state, "recipe":comparison}, "gate disagrees with controlled case")
    definition = recipe["definition"]
    need(definition["id"] == "mekanism:processing/iron/dust/from_ore"
         and definition["input"] == input_id and definition["consume"] == 1
         and definition["output"] == product and definition["produce"] == (yields if yields is not None else (2 if epochs == 0 else 3)),
         "wrong exact effective recipe")
    if state == "RECONCILED":
        need(after["cycle"] == "NATIVE_COMPLETION" and after["completedRecipeId"] == definition["id"]
             and after["power"] == "ON", "missing machine's actual native completion")
    else:
        need(after["cycle"] == "NOT_OBSERVED" and after.get("completedRecipeId") is None,
             "negative case incorrectly credited a native completion")
        if state == "UNPOWERED":
            need(before["power"] == after["power"] == "OFF" and after["input"]["count"] == 1
                 and after["output"]["count"] == delivery["recipientProductAfterTake"] == 0
                 and delivery["accepted"] is False, "power-off case moved work")
        else:
            need(after["access"] == delivery["access"] == "EXTERNAL_TRANSFER"
                 and after["input"]["count"] == 0 and after["output"]["count"] == expected_count
                 and delivery["accepted"] is True, "foreign transfer did not reproduce the same deltas")
    need(saved["world"] == "craftai-learning-" + run and saved["product"] == product
         and saved["count"] == expected_count and delivery["recipientProductAfterTake"] == expected_count
         and saved["native_fixture_actions"] is True and saved["model_called"] is False, "bad save intent")
    return (saved, scopes[0], ticks[-1])


def verify_route_binding(lines, product, consumed, retained):
    ore, nugget = "minecraft:iron_ore", "minecraft:iron_nugget"
    need({consumed,retained} == {ore,nugget} and len(lines) == 9 and lines[1]["type"] == "route_read",
         "missing native read of both qualified inputs")
    route = lines[1]["receipt"]
    need(route["stamp"] == lines[2]["receipt"]["stamp"]
         and route["powered"] is True and route["output_clear"] is True
         and route["stocks"] == {ore:1,nugget:1} and all(type(n) is int for n in route["stocks"].values()),
         "route and actual execution are not the same fresh ready station")
    need(route["rows"] == [
        {"input_id":i,"status":"effective_exact","recipe_id":"mekanism:processing/iron/dust/from_ore",
         "consume":1,"yield":2,"output":product} if i == consumed else {"input_id":i,"status":"no_match"}
        for i in (nugget,ore)] and all(type(row.get("consume")) is int and type(row.get("yield")) is int
                                      for row in route["rows"] if row["status"] == "effective_exact"),
         "not an observed exact route and independently unavailable other input")
    witness = lines[4]["receipt"]["observedInput"]
    need(witness == {"item":consumed,"count":1} and type(witness["count"]) is int,
         "machine input is not the independently observed choice")


def verify(game, run, mode="normal"):
    need(re.fullmatch(r"[0-9a-f]{16}", run) is not None and mode in ("normal", "suite", "recipe_base", "recipe_swap"), "unexpected test run")
    path = game / "craftai-live.jsonl"
    need(path.is_file() and not path.is_symlink() and path.stat().st_size < 50_000, "missing bounded evidence")
    lines = [json.loads(line, object_pairs_hook=unique_json) for line in path.read_text().splitlines()]
    unknown = [line["receipt"] for line in lines if line["type"] == "unknown"]
    if unknown:
        info = unknown[0]
        last = lines[-2]["type"] if len(lines) > 1 else "none"
        case = info.get("case", "unclassified")
        phase = info.get("phase", "unclassified")
        cause = info.get("error_type", "unclassified")
        reason = info.get("reason", "")
        allow = {
            "original-body metadata changed", "wrong game path", "wrong NeoForge version",
            "symlinked saves", "existing save; refuse test", "not the exact unpublished survival world",
            "unexpected player settings", "no native completion in bounded trial",
            "wrong staged input", "native insertion refused", "wrong input movement",
            "power-off trial moved work", "required separate actor transfer not proved",
            "machine placement failed", "wrong native machine", "recipient has unstaged inventory",
            "stale material or product before new case", "recipe absent or ambiguous",
            "current production definition differs from the pinned case",
            "native recipient rejected delivery", "gate result differs from the expected case",
            "route reload did not complete", "route reload did not replace effective object", "route stocks were not pristine",
            "route probe missing a unique target definition", "route probe differs beyond input",
            "route probe did not flip ore to nugget", "route station is not identical and ready",
            "verified observation did not train clue", "wrong source for native save snapshot",
            "baseline was not recalled", "could not remove completed baseline product",
            "fixture recipe reload exceeded its wait bound", "datapack reload had no distinct effective generation",
            "pre-reload clue was reused", "reconciled new yield did not replace old clue",
            "fixture actor already guarded", "power cut invalidated recipe",
            "could not clear the known unprocessed input", "test advanced beyond declared case list",
            "no single known trial product stack", "exact change datapack not available",
            "device, companion or recipe generation changed", "exclusive I/O no longer proved",
            "nested monitor identity differs", "native completion outside expected one-cycle trial",
            "negative fixture unexpectedly executed a native completion",
        }
        status_symbols = {"unclassified", "startup", "transition", "baseline-read", "insertion",
                          "await-completion", "delivery-or-save", "none", "launch", "case", "recipe",
                          "before", "insert", "after", "delivery", "decision", "saved", "external_move",
                          "gate_diagnostic", "route_read",
                          "BASELINE", "CHANGED_YIELD", "UNPOWERED", "FOREIGN_TRANSFER",
                          "recall_before_reload", "recall_after_reload", "recall_changed_yield", "recall_power_off",
                          "IllegalStateException", "NoSuchFileException", "FileAlreadyExistsException",
                          "CompletionException", "IllegalArgumentException", "IOException", "SecurityException",
                          "NullPointerException", "UnsupportedOperationException", "NoSuchElementException"}
        safe = [value if value in status_symbols else "unclassified" for value in (case, phase, last, cause)]
        gate = next((line["receipt"] for line in lines if line["type"] == "gate_diagnostic"), None)
        details = {}
        if gate is not None:
            for field, values in {
                "state": {"INCOMPLETE", "INVALID_IDENTITY", "DIFFERENT_TRIAL", "RECIPE_RELOADED", "NOT_FRESH",
                          "RECIPE_UNKNOWN", "NOT_CLEAN_BASELINE", "UNPOWERED", "POWER_UNKNOWN", "EXTERNAL_TRANSFER",
                          "ACCESS_UNKNOWN", "INSERT_UNCONFIRMED", "CYCLE_UNOBSERVED", "RESULT_MISMATCH",
                          "DELIVERY_UNCONFIRMED", "RECONCILED"},
                "comparison": {"NOT_CHECKED", "NO_PRIOR", "SAME", "CHANGED"},
                "power": {"ON", "OFF", "UNKNOWN"},
            }.items():
                if gate.get(field) in values: details[field] = gate[field]
            for field in ("recipient_count", "machine_product_count"):
                count = gate.get(field)
                if type(count) is int and 0 <= count <= 64: details[field] = count
        raise ValueError("fixture unknown: case=%s phase=%s last=%s error=%s" % tuple(safe)
                         + (f": {reason}" if reason in allow else "")
                         + (f"; gate={json.dumps(details)}" if details else ""))
    expected_world = "craftai-learning-" + run
    need(lines and lines[0] == {"type":"launch", "receipt":{"version":"21.1.267", "id":run, "world":expected_world}},
         "wrong exact launch")
    need([p.name for p in (game / "saves").iterdir()] == [expected_world], "not exactly one new test save")
    product = "mekanism:dust_iron"
    checks = {
        "BASELINE": ("RECONCILED", "NO_PRIOR", 2),
        "CHANGED_YIELD": ("RECONCILED", "CHANGED", 3),
        "UNPOWERED": ("UNPOWERED", "SAME", 0),
        "FOREIGN_TRANSFER": ("EXTERNAL_TRANSFER", "SAME", 3),
    }
    expected_world_dir = game / "saves" / expected_world
    need(not_locked(expected_world_dir / "session.lock"), "native world still active")
    if mode in ("recipe_base", "recipe_swap"):
        # Qualifier only, never used as a model answer or placed in the model-facing receipt.
        ore, nugget = "minecraft:iron_ore", "minecraft:iron_nugget"
        swap = mode == "recipe_swap"
        consumed, retained = (nugget,ore) if swap else (ore,nugget)
        verify_route_binding(lines,product,consumed,retained)
        saved, *_ = verify_case(lines[2:], run, product, checks["BASELINE"], int(swap), input_id=consumed, yields=2)
        body = uuid.UUID(saved["body"])
        counted = {i:saved_counts(expected_world_dir,body,i) for i in (product,consumed,retained)}
        need(counted == {product:2,consumed:0,retained:1}, "saved product or exact material movement unverified")
        evidence = {"native_completion":True,"independent_same_companion_save":True,"saved_counts":counted,
                    "current_matching_input":consumed,"nonmatching_input":retained}
    elif mode == "normal":
        saved, *_ = verify_case(lines[1:], run, product, checks["BASELINE"], 0)
        count = saved_counts(expected_world_dir, uuid.UUID(saved["body"]), product)
        need(count == 2, "saved companion inventory differs from normal case")
        evidence = {"native_completion": True, "independent_same_companion_save": True,
                    "count": count}
    else:
        sections = {}
        current = None
        extras = {}
        special = {"recall_before_reload", "recall_after_reload", "recall_changed_yield",
                   "recall_power_off", "external_move"}
        for line in lines[1:]:
            if line["type"] == "case":
                current = line["receipt"]["name"]
                need(current in checks and current not in sections, "unexpected or repeated case")
                sections[current] = (line["receipt"]["epoch"], [])
            elif line["type"] in special:
                kind = line["type"]
                need(kind not in extras, "duplicate transition observation")
                extras[kind] = (current, line["receipt"])
            else:
                need(current is not None, "unlabeled fixture receipt")
                sections[current][1].append(line)
        need(list(sections) == list(checks),
             "not all cases completed in order; observed known cases: " + ", ".join(sections))
        need(extras.get("recall_before_reload") == ("BASELINE", {"next":"REUSE_RECIPE", "epoch":0})
             and extras.get("recall_after_reload") == ("BASELINE", {"next":"CHECK_RECIPE", "epoch":1})
             and extras.get("recall_changed_yield") == ("CHANGED_YIELD", {"next":"REUSE_RECIPE", "produce":3})
             and extras.get("recall_power_off") == ("UNPOWERED", {"next":"WAIT_FOR_POWER", "epoch":1}),
             "missing recall/reload/power causal observations")
        need(extras.get("external_move", (None,))[0] == "FOREIGN_TRANSFER"
             and extras["external_move"][1]["consumed_by_external_actor"] == 1
             and extras["external_move"][1]["stored_product"] == 3,
             "missing actual foreign movement stages")
        saved_trials = {}
        identity = None
        previous_tick = -1
        trials = set()
        for case, expected in checks.items():
            epoch, records = sections[case]
            need(epoch == (0 if case == "BASELINE" else 1), "bad per-case epoch")
            saved, scope, tick = verify_case(records, run, product, expected, epoch)
            started = records[0]["receipt"]["stamp"]["tick"]
            need(previous_tick < started <= tick and scope["trial"] not in trials,
                 "overlapping or replayed fixture trials")
            previous_tick = tick
            trials.add(scope["trial"])
            comparison_scope = {k:v for k,v in scope.items() if k != "trial"}
            if identity is None:
                identity = comparison_scope
            need(comparison_scope == identity, "counterexamples were not on the same machine and recipient")
            world = game / "craftai-case-snapshots" / case / expected_world
            count = saved_counts(world, uuid.UUID(saved["body"]), product, snapshot=True)
            need(count == expected[2], "sealed case inventory differs from actual receipt")
            saved_trials[case] = {"result": expected[0], "recipe": expected[1], "independent_saved_count": count}
        count = saved_counts(expected_world_dir, uuid.UUID(identity["recipient"]), product)
        need(count == 3, "final original world does not match the last sealed case")
        evidence = {"cases": saved_trials, "independent_same_companion_save": True,
                    "final_saved_count":count}
    return {"minecraft": "1.21.1", "neoforge":"21.1.267", "fixture":mode, "result":"pass",
            "actual_stage_receipts": len(lines), "product":product, "model_called":False,
            "private_receipts_sha256":hashlib.sha256(path.read_bytes()).hexdigest(), **evidence}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("game", type=Path)
    parser.add_argument("run")
    parser.add_argument("--mode", choices=("normal", "suite", "recipe_base", "recipe_swap"), default="normal")
    args = parser.parse_args()
    print(json.dumps(verify(args.game.resolve(strict=True), args.run, args.mode), ensure_ascii=False, indent=2))
