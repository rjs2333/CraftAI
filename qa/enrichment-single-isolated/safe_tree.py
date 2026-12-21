"""Pinned directory FDs for unavoidable game-created input. No leaf/path follows or blocking FIFOs."""
from contextlib import contextmanager
import fcntl
import os
import stat
from pathlib import Path

DIR_FLAGS = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW | os.O_CLOEXEC
FILE_FLAGS = os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK | os.O_CLOEXEC


def good(ok):
    if not ok:
        raise ValueError("shared_input_rejected")


def component(name):
    good(type(name) is str and name not in {"", ".", ".."} and "/" not in name and "\0" not in name)
    return name


def seal(st):
    return st.st_dev, st.st_ino, st.st_size, st.st_mtime_ns, st.st_ctime_ns, st.st_mode, st.st_nlink, st.st_uid


@contextmanager
def root_fd(path):
    path=Path(path)
    good(path.is_absolute() and path==Path(os.path.normpath(path)))
    fd=os.open("/",DIR_FLAGS)
    try:
        for name in path.parts[1:]:
            new=os.open(component(name),DIR_FLAGS,dir_fd=fd)
            os.close(fd)
            fd=new
        stat_root(os.fstat(fd),os.getuid())
        yield fd
    finally:
        os.close(fd)


def stat_root(meta,uid,dev=None):
    good(stat.S_ISDIR(meta.st_mode) and meta.st_uid==uid and not meta.st_mode&0o7022
         and (dev is None or meta.st_dev==dev))


@contextmanager
def directory(parent,*names):
    original=os.fstat(parent)
    uid,dev=os.getuid(),original.st_dev
    stat_root(original,uid)
    fd=os.dup(parent)
    try:
        for name in names:
            new=os.open(component(name),DIR_FLAGS,dir_fd=fd)
            os.close(fd)
            fd=new
            stat_root(os.fstat(fd),uid,dev)
        yield fd
    finally:
        os.close(fd)


def absent(parent,name):
    try: os.stat(component(name),dir_fd=parent,follow_symlinks=False)
    except FileNotFoundError: return True
    return False


@contextmanager
def regular(parent,name,limit,exact_mode=None,exact_size=None):
    good(type(limit) is int and 0<limit<=16*1024*1024)
    parent_stat=os.fstat(parent)
    stat_root(parent_stat,os.getuid())
    component(name)
    def check(meta):
        good(stat.S_ISREG(meta.st_mode) and meta.st_uid==os.getuid() and meta.st_dev==parent_stat.st_dev and meta.st_nlink==1
             and not meta.st_mode&0o7133 and 0<meta.st_size<=limit
             and (exact_mode is None or stat.S_IMODE(meta.st_mode)==exact_mode)
             and (exact_size is None or meta.st_size==exact_size))
    seen=os.stat(name,dir_fd=parent,follow_symlinks=False)
    check(seen)
    fd=os.open(name,FILE_FLAGS,dir_fd=parent)
    try:
        meta=os.fstat(fd)
        check(meta)
        good(seal(meta)==seal(seen))
        yield fd,meta
        good(seal(os.fstat(fd))==seal(meta))
    finally:
        os.close(fd)


def load(parent,name,limit,exact_mode=None):
    with regular(parent,name,limit,exact_mode) as (fd,meta):
        result=bytearray()
        while len(result)<=limit:
            piece=os.read(fd,min(65536,limit+1-len(result)))
            if not piece: break
            result.extend(piece)
        good(len(result)==meta.st_size<=limit)
        return bytes(result)


def lock_free(parent,probe):
    with regular(parent,"session.lock",3,exact_size=3) as (fd,_):
        return probe(fd)
