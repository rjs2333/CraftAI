"""Read native save and lock, adapted from CraftAI qa/mekanism/verify_save.py."""
import ctypes
import fcntl
import gzip
import io
import os
from pathlib import Path
import struct
import uuid

LIMIT = 16 * 1024 * 1024
ALLOY = "allthemodium:unobtainium_vibranium_alloy_block"


def need(ok, why):
    if not ok:
        raise ValueError(why)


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


def check_final_save(world, selected):
    player = world / "playerdata" / (str(selected) + ".dat")
    need(world.is_dir() and not world.is_symlink() and not player.parent.is_symlink()
         and not_locked(world / "session.lock"), "native_world_lock_unavailable")
    level = nbt(world / "level.dat")["Data"]
    body = nbt(player)
    need(level["GameType"] == 0 and not level["allowCommands"] and level["LevelName"] == world.name
         and body["playerGameType"] == 0 and body["Dimension"] == "minecraft:overworld"
         and uuid.UUID(bytes=struct.pack(">4i", *body["UUID"])) == selected, "wrong_native_companion")
    rows = body["Inventory"]
    need(type(rows) is list and len(rows) == 6, "wrong_native_save_slots")
    items = {r["Slot"]: r for r in rows}
    counts = {0: 7, 10: 1, 11: 2, 12: 3, 13: 4, 14: 32}
    need(set(items) == set(counts) and all(type(items[k]["count"]) is int and items[k]["count"] == count
         and items[k]["id"] == (ALLOY if k != 14 else "minecraft:cobblestone") for k, count in counts.items()),
         "wrong_native_save_contents")
    cc = [items[k].get("components", {}) for k in (0, 10, 11, 12, 13)]
    need(all(type(x) is dict for x in cc) and cc[0] == {}, "bad_saved_component_maps")
    plain, exact, named, enchanted, extra = cc
    en, name, lore = "minecraft:enchantments", "minecraft:custom_name", "minecraft:lore"
    ench = exact.get(en)
    need(set(exact) == {en, name} and bool(exact.get(name)) and type(ench) is dict
         and ench.get("levels") == {"minecraft:unbreaking": 1}, "wrong_saved_exact_components")

    def without(parts, key):
        return {k: v for k, v in parts.items() if k not in (key, "!" + key)}

    need(en not in named and name not in enchanted
         and without(named, en) == {name: exact[name]} and without(enchanted, name) == {en: exact[en]}
         and set(extra) == {en, name, lore} and bool(extra.get(lore)) and without(extra, lore) == exact,
         "native_saved_negative_components_changed")
    need(not_locked(world / "session.lock"), "native_world_lock_changed")
