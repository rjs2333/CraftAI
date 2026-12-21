"""No Minecraft: exercise the production supervisor against harmless Linux processes."""
import fcntl
from pathlib import Path
import os
import signal
import subprocess
import sys
import tempfile
import time

import client_session as session

SELF = Path(__file__).resolve()


def launch_child(mode, folder):
    # Called as the adapter, in the isolated group. The grandchild keeps fd 9,
    # equivalent to the real client stack; native-shaped save is just a marker.
    def kid(role):
        return subprocess.Popen((sys.executable, "-B", str(SELF), role, str(folder)),
                                pass_fds=(9,))
    if mode == "normal":
        kid("save").wait()
        return 0
    if mode == "normal_late":
        kid("save")
        return 0
    if mode in {"wrap_exits", "wrap_dies_on_term", "escape"}:
        kid("escape-kid" if mode == "escape" else "ignore-term-kid")
        wait_file(folder / "kid")
        if mode == "wrap_dies_on_term":
            signal.signal(signal.SIGTERM, lambda *_: sys.exit(7))
            (folder / "wrapper").write_text("ready")
            time.sleep(4)
        return 0
    if mode == "save":
        time.sleep(0.20)
        (folder / "save").write_text("closed_normally")
        return 0
    if mode in {"escape-kid", "ignore-term-kid"}:
        if mode == "escape-kid":
            os.setsid()
        else:
            signal.signal(signal.SIGTERM, signal.SIG_IGN)
        (folder / "kid").write_text(str(os.getpid()))
        time.sleep(3)
        return 0
    return 7


def wait_file(path):
    until = time.monotonic() + 5
    while time.monotonic() < until:
        if path.is_file() and path.stat().st_size:
            return
        time.sleep(0.01)
    raise AssertionError("no expected marker")


def fd_unlocked(folder):
    with (folder / "lock").open("r") as fd:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return False
        return True


def old_timeout(folder):
    fd = os.open(folder / "lock", os.O_CREAT | os.O_WRONLY, 0o600)
    os.dup2(fd, 9)
    fcntl.flock(9, fcntl.LOCK_EX | fcntl.LOCK_NB)
    # Same GNU timeout contract that used to gate the game. None of the
    # bounded helpers is a game or an unrelated service.
    result = subprocess.run(("/usr/bin/timeout", "--kill-after=0.20s", "0.65s",
                             sys.executable, "-B", str(SELF), "wrap_dies_on_term", str(folder)),
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, pass_fds=(9,), timeout=4)
    return result.returncode


def supervised(mode, folder):
    # Dedicated process just like production (important for subreaper semantics).
    fd = os.open(folder / "lock", os.O_CREAT | os.O_WRONLY, 0o600)
    os.dup2(fd, 9)
    fcntl.flock(9, fcntl.LOCK_EX | fcntl.LOCK_NB)
    result = session.run((sys.executable, "-B", str(SELF), mode, str(folder)),
                         folder / "private.log", folder / "proof",
                         budget=0.65 if mode == "wrap_dies_on_term" else 3.0,
                         term_grace=0.20, exit_grace=0.38, kill_bound=0.36)
    print(result)
    return session.STATUS[result]


def live(pid):
    result = session.member_stat(Path(f"/proc/{pid}/stat"))
    return result is not None and result[0] not in (b"Z", b"X", b"x")


def main():
    with tempfile.TemporaryDirectory(prefix="craftai-session-controls.") as temp:
        root = Path(temp)
        sibling = subprocess.Popen(("/usr/bin/sleep", "20"), start_new_session=True)
        try:
            old = root / "legacy_timeout"
            old.mkdir()
            result = subprocess.run((sys.executable, "-B", str(SELF), "--old-control", str(old)), timeout=5)
            wait_file(old / "kid")
            old_pid = int((old / "kid").read_text())
            assert result.returncode == 124 and live(old_pid) and not fd_unlocked(old)
            # The old and escaped fixture children self-expire, no external cleanup.
            cases = {
                "normal": "normal", "normal_late": "normal", "adapter_failure": "adapter_failed",
                "wrap_exits": "residual_after_exit", "wrap_dies_on_term": "timed_out",
                "signal_interrupt": "interrupted", "escape": "session_unverified",
            }
            for name, expected in cases.items():
                work = root / name
                work.mkdir()
                child = subprocess.Popen((sys.executable, "-B", str(SELF), "--control",
                                          "wrap_dies_on_term" if name == "signal_interrupt" else name, str(work)),
                                          stdout=subprocess.PIPE, stderr=subprocess.PIPE)
                if name == "signal_interrupt":
                    wait_file(work / "wrapper")
                    child.send_signal(signal.SIGTERM)
                out, err = child.communicate(timeout=8)
                assert not err and out.decode().strip() == expected and child.returncode == session.STATUS[expected], name
                verified = expected != "session_unverified"
                assert session.proof_present(work / "proof") is verified, name
                assert fd_unlocked(work) is verified, name
                if name in {"normal", "normal_late"}:
                    assert (work / "save").read_text() == "closed_normally", name
                if (work / "kid").is_file():
                    pid = int((work / "kid").read_text())
                    assert live(pid) is (name == "escape"), name
                    if name == "escape":
                        # It is deliberately not our signal target. Its own fixed timer ends it.
                        for _ in range(300):
                            if not live(pid):
                                break
                            time.sleep(0.02)
                        assert not live(pid) and fd_unlocked(work)
                assert sibling.poll() is None
            assert not live(old_pid) and fd_unlocked(old)
            assert (root / "normal/proof").is_file()
            outside = root / "fake-proof"
            outside.symlink_to(root / "normal/proof")
            assert not session.proof_present(outside)
            outside.unlink()
            outside.write_bytes(session.PROOF + b"some private-looking data")
            outside.chmod(0o600)
            assert not session.proof_present(outside)
        finally:
            sibling.terminate()
            sibling.wait(timeout=3)
    print("PASS real client sessions: old GNU timeout leaks until fixture self-exits; normal save, naturally late save, failed wrapper, early wrapper exit, TERM-first wrapper with surviving grandchild, interruption, unrelated sibling, escaped-session refusal and proof controls; no game")


if __name__ == "__main__":
    if len(sys.argv) == 4 and sys.argv[1] == "--control":
        raise SystemExit(supervised(sys.argv[2], Path(sys.argv[3])))
    if len(sys.argv) == 3 and sys.argv[1] == "--old-control":
        raise SystemExit(old_timeout(Path(sys.argv[2])))
    if len(sys.argv) == 3:
        raise SystemExit(launch_child(sys.argv[1], Path(sys.argv[2])))
    main()
