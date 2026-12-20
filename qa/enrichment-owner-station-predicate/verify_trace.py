"""Read-only allowlist for isolated fixed trace. Never echoes rows, identifiers or errors."""
import os
from pathlib import Path
import re
import stat

PREDICATES=set(("not_reached available not_loaded world_border owner_interact companion_interact owner_range "
                "owner_sight companion_range companion_sight no_block_entity removed_block_entity other_level "
                "wrong_block_entity_position mekanism_version wrong_native_type native_entity_replaced "
                "wrong_registry_block duplicate_identity owner_native_acl companion_native_acl").split())
TERMINAL=set("owner_scope_denied companion_missing companion_ambiguous owner_ray_denied station_denied lease_denied attach_denied server_bound".split())

def verify(game, *, closed=False, accepted=None):
    try:
        if not game.is_absolute() or game.resolve()!=game or not game.is_dir(): return None
        fd=os.open(game/"owner-lua-phase.private",os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as f:
            if not stat.S_ISREG(os.fstat(f.fileno()).st_mode): return None
            blob=f.read(4097)
        if not blob.endswith(b"\n") or len(blob)>4096: return None
        rows=blob.decode("ascii").splitlines()
        if any(not re.fullmatch(r"[a-z_]+ [a-z_]+",row,re.ASCII) for row in rows): return None
        if any(row.startswith("fixture ") or row in {"ui withdrawal_input_requested","ui native_withdrawal_seen"} for row in rows):
            return None
        required=("case cancelled","callback validated","ui approve_key_received")
        indices=[rows.index(row) for row in required]
        if any(rows.count(row)!=1 for row in required) or indices!=sorted(indices): return None
        fields={k:[r.split(" ")[1] for r in rows if r.startswith(k+" ")]
                for k in ("case","predicate","captured_expected","approval_terminal")}
        if fields["case"]!=["cancelled"] or len(fields["approval_terminal"])!=1: return None
        outcome=fields["approval_terminal"][0]
        if outcome not in TERMINAL: return None
        terminal_index=rows.index("approval_terminal "+outcome)
        if closed:
            chain=("game mod_ready","game world_requested","game integrated_seen","game body_staged",
                   "ui body_client_ack","ui cancel_dialog_seen","ui cancelled_gui","case cancelled",
                   "callback queued","callback started","callback settle_observed","callback settled",
                   "callback validated","ui confirm_dialog_seen","ui yes_focus_verified",
                   "ui approve_input_requested","ui approve_key_received","approval_terminal "+outcome,
                   "game close_started","game native_stopping","game native_stopped","game close_returned")
            if any(rows.count(marker)!=1 for marker in chain) or list(map(rows.index,chain))!=sorted(map(rows.index,chain)):
                return None
            events=("callback called","callback ending_observed","callback ended_ok",
                    "callback finish_observed","callback finished")
            if any(rows.count(marker)!=1 or not rows.index("callback started")<rows.index(marker)<
                   rows.index("callback settle_observed") for marker in events):
                return None
            if any(rows.index(before)>=rows.index(after) for before,after in
                   (("callback ending_observed","callback ended_ok"),("callback finish_observed","callback finished"))):
                return None
            if [marker for marker in rows if marker.startswith(("game ","ui ","callback ")) and
                marker not in {*events,"ui focus_input_requested"}]!=list(marker for marker in chain
                if marker.startswith(("game ","ui ","callback "))):
                return None
            if type(accepted) is not int or accepted not in {4,5} or rows.count("ui focus_input_requested")!=accepted-4:
                return None
            if accepted==5:
                if not (
                     rows.index("ui confirm_dialog_seen")<rows.index("ui focus_input_requested")<rows.index("ui yes_focus_verified")):
                    return None
        reasons,captured=fields["predicate"],fields["captured_expected"]
        if outcome in {"owner_scope_denied","companion_missing","companion_ambiguous"} and not reasons and not captured:
            if indices[-1]>=terminal_index: return None
            return f"STATION_PREDICATE terminal={outcome} first=unobserved captured_expected=unobserved"
        if (len(reasons)!=1 or reasons[0] not in PREDICATES or len(captured)!=1 or captured[0] not in {"yes","no"}
                or not indices[-1]<rows.index("predicate "+reasons[0])<rows.index("captured_expected "+captured[0])<terminal_index):
            return None
        reason=reasons[0]
        if outcome=="owner_ray_denied":
            if reason!="not_reached": return None
        elif outcome=="station_denied":
            if reason in {"not_reached","available"}: return None
        elif outcome in {"server_bound","attach_denied","lease_denied"}:
            if reason!="available": return None
        else: return None
        return f"STATION_PREDICATE terminal={outcome} first={reason} captured_expected={captured[0]}"
    except (OSError,ValueError,RuntimeError,UnicodeError):
        return None
