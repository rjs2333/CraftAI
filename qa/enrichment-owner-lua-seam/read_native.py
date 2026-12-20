"""Read native save and lock, adapted from CraftAI qa/mekanism/verify_save.py."""
import ctypes
import fcntl
import gzip
import io
import os
import struct

LIMIT = 16 * 1024 * 1024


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
