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


def saved_chunk(world, x, z):
    cx, cz = x // 16, z // 16
    path = world / "region" / f"r.{cx // 32}.{cz // 32}.mca"
    need(not path.parent.is_symlink() and path.is_file() and not path.is_symlink(), "native_region_unavailable")
    with path.open("rb") as f:
        f.seek(4 * ((cx % 32) + 32 * (cz % 32)))
        token = f.read(4)
        need(len(token) == 4, "native_region_header_missing")
        sector, span = int.from_bytes(token[:3], "big"), token[3]
        need(sector >= 2 and span > 0, "native_chunk_location_invalid")
        f.seek(4096 * sector)
        size = f.read(4)
        need(len(size) == 4, "native_chunk_header_missing")
        n = int.from_bytes(size, "big")
        need(1 < n <= span * 4096 - 4 and f.read(1) == b"\x02", "native_chunk_wrong_compression")
        chunk = f.read(n - 1)
        need(len(chunk) == n - 1, "native_chunk_truncated")
    decoder = zlib.decompressobj()
    raw = decoder.decompress(chunk, LIMIT + 1)
    need(decoder.eof and len(raw) <= LIMIT and not decoder.unused_data, "native_chunk_invalid_compression")
    data = nbt_data(raw)
    need((data["xPos"], data["zPos"]) == (cx, cz), "wrong_native_chunk_identity")
    return data


class WorldReader:
    def __init__(self, world):
        self.world, self.chunks = world, {}

    def chunk(self, x, z):
        key = x // 16, z // 16
        if key not in self.chunks:
            self.chunks[key] = saved_chunk(self.world,x,z)
        return self.chunks[key]

    def block(self, xyz):
        x,y,z = xyz
        data = self.chunk(x,z)
        sections = [s for s in data["sections"] if s["Y"]==y//16]
        if not sections or len(sections)==1 and "block_states" not in sections[0]:
            return {"Name":"minecraft:air"}
        need(len(sections)==1,"ambiguous_section")
        states=sections[0]["block_states"]
        palette=states["palette"]
        need(type(palette) is list and 1 <= len(palette) <= 4096, "bad_block_palette")
        if len(palette)==1:
            return palette[0]
        bits=max(4,(len(palette)-1).bit_length())
        per=64//bits
        pos=(y%16)*256+(z%16)*16+x%16
        j=((states["data"][pos//per] & ((1<<64)-1))>>((pos%per)*bits)) & ((1<<bits)-1)
        return palette[j]

    def tile(self, xyz, expected):
        x,y,z=xyz
        hits=[e for e in self.chunk(x,z)["block_entities"] if tuple(e.get(k) for k in ("x","y","z")) == xyz]
        need(len(hits)==1 and hits[0].get("id")==expected,"wrong_saved_tile")
        return hits[0]
