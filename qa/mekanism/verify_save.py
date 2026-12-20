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


def saved_counts(world, expected_uuid, product):
    need(world.is_dir() and not world.is_symlink() and not_locked(world / "session.lock"),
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
    need(not_locked(world / "session.lock"), "native world lock changed during readback")
    return current


def verify(game, run):
    need(re.fullmatch(r"[0-9a-f]{16}", run) is not None, "unexpected test run ID")
    path = game / "craftai-live.jsonl"
    need(path.is_file() and not path.is_symlink() and path.stat().st_size < 50_000, "missing bounded evidence")
    lines = [json.loads(line, object_pairs_hook=unique_json) for line in path.read_text().splitlines()]
    need([entry["type"] for entry in lines] == ["launch", "recipe", "before", "insert", "after",
                                               "delivery", "decision", "saved"], "incomplete actual fixture receipts")
    launch, recipe, before, insert, after, delivery, decision, saved = (entry["receipt"] for entry in lines)
    expected_world = "craftai-learning-" + run
    need(launch == {"version":"21.1.267", "id":run, "world":expected_world}, "wrong exact launch")
    need([p.name for p in (game / "saves").iterdir()] == [expected_world], "not exactly one new test save")
    scopes = [record["stamp"]["scope"] for record in (recipe, before, insert, after, delivery)]
    need(all(scope == scopes[0] for scope in scopes) and scopes[0]["launch"] == run
         and scopes[0]["recipient"] == saved["body"], "split receipt, run or recipient")
    ticks = [record["stamp"]["tick"] for record in (recipe, before, insert, after, delivery)]
    need(all(type(tick) is int and tick >= 0 for tick in ticks)
         and sorted(set(ticks)) == ticks and len(ticks) == 5, "backdated or repeated evidence")
    need(decision == {"state":"RECONCILED", "recipe":"NO_PRIOR"} and after["cycle"] == "NATIVE_COMPLETION"
         and after["completedRecipeId"] == recipe["definition"]["id"], "normal gate was not accepted")
    product = "mekanism:dust_iron"
    need(saved["world"] == expected_world and saved["product"] == product and saved["count"] == 2
         and saved["native_fixture_actions"] is True and saved["model_called"] is False,
         "missing exact save intent")
    count = saved_counts(game / "saves" / expected_world, uuid.UUID(saved["body"]), product)
    need(count == 2, "saved companion inventory differs from normal case")
    return {"minecraft": "1.21.1", "neoforge":"21.1.267", "fixture":"normal",
            "result":"pass", "actual_stage_receipts": len(lines), "native_completion":True,
            "independent_same_companion_save":True, "product":product, "count":count,
            "model_called":False, "private_receipts_sha256":hashlib.sha256(path.read_bytes()).hexdigest()}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("game", type=Path)
    parser.add_argument("run")
    args = parser.parse_args()
    print(json.dumps(verify(args.game.resolve(strict=True), args.run), ensure_ascii=False, indent=2))
