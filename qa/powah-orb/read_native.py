"""Read native save, chunk and lock, adapted from CraftAI qa/mekanism/verify_save.py."""
import ctypes
import fcntl
import gzip
import io
import os
from pathlib import Path
import struct
import zlib

LIMIT = 16 * 1024 * 1024
PRODUCT = "powah:crystal_nitro"


def need(ok, why):
    if not ok:
        raise ValueError(why)


def nbt(path):
    need(path.is_file() and not path.is_symlink(), "not an exact native save file")
    with gzip.open(path) as compressed:
        raw = compressed.read(LIMIT + 1)
    return nbt_data(raw)


def nbt_data(raw):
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


def persisted_orb(world, coords):
    need(type(coords) is list and len(coords) == 3 and all(type(i) is int and abs(i) <= 30_000_000 for i in coords),
         "invalid_private_site")
    x, y, z = coords
    need(-2048 <= y <= 2047 and world.is_dir() and not world.is_symlink() and not_locked(world / "session.lock"),
         "native_world_lock_unavailable")
    level = nbt(world / "level.dat")["Data"]
    need(level["GameType"] == 1 and not level["allowCommands"] and level["LevelName"] == world.name, "wrong_native_world")
    cx, cz = x // 16, z // 16
    path = world / "region" / f"r.{cx // 32}.{cz // 32}.mca"
    need(not path.parent.is_symlink() and path.is_file() and not path.is_symlink(), "native_region_unavailable")
    with path.open("rb") as f:
        offset = 4 * ((cx % 32) + 32 * (cz % 32))
        f.seek(offset)
        token = f.read(4)
        need(len(token) == 4, "native_region_header_missing")
        sector, span = int.from_bytes(token[:3], "big"), token[3]
        need(sector >= 2 and span > 0, "native_chunk_location_invalid")
        f.seek(4096 * sector)
        size = f.read(4)
        need(len(size) == 4, "native_chunk_header_missing")
        n = int.from_bytes(size, "big")
        need(1 < n <= span * 4096 - 4 and f.read(1) == b"\x02", "native_chunk_wrong_length_or_compression")
        chunk = f.read(n - 1)
        need(len(chunk) == n - 1, "native_chunk_truncated")
    decoder = zlib.decompressobj()
    raw = decoder.decompress(chunk, LIMIT + 1)
    need(decoder.eof and len(raw) <= LIMIT and not decoder.unused_data, "native_chunk_invalid_compressed_data")
    data = nbt_data(raw)
    need((data["xPos"], data["zPos"]) == (cx, cz), "wrong_native_chunk_identity")
    entities = [e for e in data["block_entities"] if [e.get(k) for k in ("x", "y", "z")] == coords]
    need(len(entities) == 1 and entities[0].get("id") == "powah:energizing_orb", "wrong_saved_orb_identity")
    tile = entities[0]
    need(tile.get("Size") == 7 and type(tile.get("Items")) is list and len(tile["Items"]) == 1,
         "wrong_saved_orb_inventory_shape")
    product = tile["Items"][0]
    need(product.get("Slot") == 0 and type(product.get("count")) is int and product["count"] == 16
         and product.get("id") == PRODUCT and not product.get("components"), "saved_orb_output_does_not_match")
    need(not_locked(world / "session.lock"), "native_world_lock_changed")
