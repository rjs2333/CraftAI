"""Bound only this QA client's Linux session, independently of adapter lifetime."""
import ctypes
import math
import os
from pathlib import Path
import signal
import stat
import subprocess
import sys
import time

LIVE_TIMEOUT = 11 * 60
TERM_GRACE = 15
EXIT_GRACE = 5
KILL_BOUND = 5
POLL = 0.05
PROOF = b"client_session_quiet\n"
STOPS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP)
STATUS = {
    "normal": 0, "adapter_failed": 10, "timed_out": 11, "interrupted": 12,
    "residual_after_exit": 13, "session_unverified": 14,
}


def member_stat(path):
    try:
        raw = path.read_bytes()
    except (FileNotFoundError, ProcessLookupError):
        return None
    # comm in /proc/PID/stat may contain whitespace or ')'; never print it.
    end = raw.rfind(b")")
    if end < 0:
        raise ValueError("proc_stat")
    fields = raw[end + 2:].split()
    return fields[0], int(fields[1]), int(fields[2]), int(fields[3])


def subreaper():
    # Adopt orphaned descendants. This allows detection (not signalling) if the
    # primary adapter's own descendant deliberately moves out of the session.
    libc = ctypes.CDLL(None, use_errno=True)
    if libc.prctl(36, 1, 0, 0, 0) != 0:  # PR_SET_CHILD_SUBREAPER
        raise OSError(ctypes.get_errno(), "subreaper")


def activity(group):
    own, other = False, False
    with os.scandir("/proc") as entries:
        for entry in entries:
            if not entry.name.isascii() or not entry.name.isdecimal():
                continue
            row = member_stat(Path(entry.path) / "stat")
            if row is None:
                continue
            state, parent, pgrp, sid = row
            if state in (b"Z", b"X", b"x"):
                continue
            if pgrp == group and sid == group:
                own = True
            elif sid == group or parent == os.getpid():
                # In-session process in a different group, or an escaped
                # descendant adopted by this dedicated supervisor. No killpg
                # or per-PID signals are ever sent to those processes.
                other = True
    return own, other


def signal_group(leader, signum):
    # Only a direct Popen child with start_new_session=True. Never reap it before
    # the last signal; the live/zombie PID anchors the group against PID reuse.
    if leader <= 1 or leader == os.getpid() or leader == os.getpgrp():
        raise ValueError("bad_group")
    try:
        os.killpg(leader, signum)
    except ProcessLookupError:
        pass


def settle(child, stopped, budget, term_grace, exit_grace, kill_bound):
    deadline = time.monotonic() + budget
    natural_deadline, stop_deadline, kill_deadline = None, None, None
    result, quiet_samples = None, 0
    while True:
        # waitid observes the real status without freeing the group number.
        leader = os.waitid(os.P_PID, child.pid, os.WEXITED | os.WNOHANG | os.WNOWAIT)
        own, other = activity(child.pid)
        now = time.monotonic()
        quiet_samples = quiet_samples + 1 if leader is not None and not own and not other else 0
        if quiet_samples >= 2:
            code = child.wait()
            try:
                while os.waitpid(-1, os.WNOHANG)[0] != 0:
                    pass
            except ChildProcessError:
                pass
            return result or ("interrupted" if stopped else "normal" if code == 0 else "adapter_failed")
        if kill_deadline is not None:
            if now >= kill_deadline:
                return "session_unverified"
            # Retake the group in case a dying member forked during signal delivery.
            signal_group(child.pid, signal.SIGKILL)
        elif stop_deadline is not None:
            if now >= stop_deadline:
                signal_group(child.pid, signal.SIGKILL)
                kill_deadline = now + kill_bound
        else:
            if leader is not None and natural_deadline is None:
                natural_deadline = now + exit_grace
            if stopped:
                result = "interrupted"
            elif natural_deadline is not None and now >= natural_deadline:
                result = "residual_after_exit"
            elif now >= deadline and (leader is None or own or other):
                result = "timed_out"
            if result is not None:
                signal_group(child.pid, signal.SIGTERM)
                stop_deadline = now + term_grace
        time.sleep(POLL)


def run(command, console, proof, budget=LIVE_TIMEOUT, term_grace=TERM_GRACE,
        exit_grace=EXIT_GRACE, kill_bound=KILL_BOUND, lock_fd=9):
    if not sys.platform.startswith("linux"):
        return "session_unverified"
    if not all(type(n) in (int, float) and math.isfinite(n) and n > 0
               for n in (budget, term_grace, exit_grace, kill_bound)):
        return "session_unverified"
    stopped = []
    handlers = {n: signal.signal(n, lambda number, _: stopped.append(number)) for n in STOPS}
    child = None
    try:
        subreaper()
        if lock_fd is not None:
            os.fstat(lock_fd)  # preserve just the original flock descriptor in the child
        if os.path.lexists(proof):
            return "session_unverified"
        fd = os.open(console, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        with os.fdopen(fd, "wb") as private:
            if stopped:
                return "session_unverified"
            child = subprocess.Popen(command, start_new_session=True, stdin=subprocess.DEVNULL,
                                     stdout=private, stderr=subprocess.STDOUT,
                                     pass_fds=() if lock_fd is None else (lock_fd,))
            outcome = settle(child, stopped, budget, term_grace, exit_grace, kill_bound)
        if outcome == "session_unverified":
            # An unverified group is never given a proof marker or permission to delete the save.
            return outcome
        fd = os.open(proof, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
        with os.fdopen(fd, "wb") as node:
            node.write(PROOF)
        return outcome
    except (OSError, ValueError, IndexError, subprocess.SubprocessError):
        # Error while inspecting the group: at most signal the still-unreaped group we started.
        if child is not None and child.returncode is None:
            try:
                signal_group(child.pid, signal.SIGKILL)
            except (OSError, ValueError):
                pass
        return "session_unverified"
    finally:
        for n, handler in handlers.items():
            signal.signal(n, handler)


def proof_present(proof):
    try:
        fd = os.open(proof, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW)
        with os.fdopen(fd, "rb") as inp:
            st = os.fstat(inp.fileno())
            return (stat.S_ISREG(st.st_mode) and st.st_uid == os.geteuid()
                    and stat.S_IMODE(st.st_mode) == 0o600 and inp.read(len(PROOF) + 1) == PROOF)
    except OSError:
        return False


def main(args):
    try:
        if len(args) == 2 and args[0] == "--check-proof":
            return 0 if proof_present(Path(args[1])) else STATUS["session_unverified"]
        if len(args) != 3:
            return STATUS["session_unverified"]
        adapter, console, proof = (Path(p) for p in args)
        if not all(p.is_absolute() for p in (adapter, console, proof)):
            return STATUS["session_unverified"]
        result = run((str(adapter),), console, proof)
    except Exception:
        result = "session_unverified"
    print(f"{'PASS' if result == 'normal' else 'FAIL'} client_session_{result}", flush=True)
    return STATUS[result]


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
