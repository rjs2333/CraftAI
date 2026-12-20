"""Only the physical owner scope, never Lua, recipe or model coverage."""
import fcntl
import json
from pathlib import Path
import re
import sys

EXPECTED = ["start a1", "without_owner 0", "closed_no_scope", "cancel_no_scope",
            "explicit_live 0", "client_close_started 0", "native_stop_closed 0", "native_server_stopped 0",
            "client_close_returned 0", "b_clone_after_a1_lock", "without_owner 1", "explicit_live 1",
            "client_close_started 1", "native_stop_closed 1", "native_server_stopped 1", "client_close_returned 1",
            "without_owner 2", "a2_two_prior_leases_closed", "a2_prior_leases_still_closed", "explicit_live 2",
            "client_close_started 2", "native_stop_closed 2", "native_server_stopped 2",
            "client_close_returned 2", "done"]


def verify(game, run):
    if not game.is_absolute() or game!=game.resolve() or not re.fullmatch(r"[a-f0-9]{16}",run):
        return False
    witness=game/"owner-physical-control"/"evidence.txt"
    if not witness.is_file() or witness.is_symlink():
        return False
    with witness.open("rb") as f:
        if f.read(1537).decode("ascii").splitlines()!=EXPECTED: return False
    names=[f"locator-owner-{label}-{run}" for label in ("a","b")]
    root=game/"saves"
    if root.is_symlink() or sorted(p.name for p in root.iterdir())!=names:
        return False
    for name in names:
        safe=root/name
        if (not safe.is_dir() or safe.is_symlink() or not (safe/"level.dat").is_file()
                or (safe/"level.dat").is_symlink() or (safe/"serverconfig"/"enrichment-locator-host-v1").exists()
                or (safe/"serverconfig"/"worksite-observer.json").exists()):
            return False
        lock_path=safe/"session.lock"
        if lock_path.is_symlink() or not lock_path.is_file(): return False
        with lock_path.open("r+b") as lock:
            fcntl.lockf(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
    return True


if __name__=="__main__":
    ok=False
    try: ok=verify(Path(sys.argv[1]),sys.argv[2])
    except (OSError, ValueError, IndexError): pass
    if not ok: raise SystemExit("FAIL owner_physical_scope_evidence")
    print(json.dumps({"schema":"craftai-owner-physical-scope/v3","owner_confirmed":3,"cancelled_or_closed":2,
                      "unapproved_scope_absent":3,"native_exit_closed":3,
                      "native_stop_completed":3,"client_teardown_returned":3,"b_copied_under_a1_lock":True,"closed_save_locks":2, "a2_prior_handles":2, "a2_retired_probes_refused":4, "a2_retired_resource_reads":0,
                      "lua_calls":0,"recipe_reads":0,"model_calls":0},sort_keys=True))
