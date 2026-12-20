"""Bounded, allowlisted failure telemetry; never a success receipt or a source of authorization."""
import os
from pathlib import Path
import re
import stat
import sys

FIELDS={
    "game":set("none mod_ready world_requested integrated_seen body_staged close_started native_stopping native_stopped close_returned".split()),
    "ui":set("none body_client_ack cancel_dialog_seen cancelled_gui confirm_dialog_seen approve_input_requested withdrawal_input_requested native_withdrawal_seen".split()),
    "binding":set("none attach_attempt attached attach_refused".split()),
    "case":set("none cancelled owner_read owner_recall wrong_site withdrawn".split()),
    "callback":set("none queued started called ending_observed ended_ok finish_observed finished settle_observed settled validated".split()),
    "fixture":set("none client server dispatcher stopping stopped client_initial_deadline client_request_deadline server_request_deadline callback_status native_counters".split()),
}
STAGES=set("entry preflight pins profile claim spawn input client_wait client_exit save_readback complete".split())
DRIVER=set(("not_started","io_or_x11","display_preflight","unsafe_request_path","bad_request","request_order",
            "window_lookup_empty","x11_display_unavailable","x11_display_geometry","no_window","multiple_windows",
            "invalid_window_id","window_unbound","wrong_focus","window_binding_lost","click_bounds",
            "zero_request_timeout","next_request_timeout","wrapper_exited","complete"))
SAVE=set("none receipt_order receipt_values locks policy_absent nbt_checked inventory_checked".split())
ORDER=("stage","driver","accepted",*FIELDS,"save")


def bounded(path,maximum):
    fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as f:
        if not stat.S_ISREG(os.fstat(f.fileno()).st_mode): return None
        raw=f.read(maximum+1)
    if len(raw)>maximum: return None
    return raw.decode("ascii")


def progress(game):
    result=dict.fromkeys(FIELDS,"none")
    if game is None: return result
    try:
        if not game.is_absolute() or game.resolve()!=game or not game.is_dir(): return result
        raw=bounded(game/"owner-lua-phase.private",4096)
        if not raw or not raw.endswith("\n"): return result
        read=result.copy()
        for row in raw.splitlines():
            fields=row.split(" ")
            if len(fields)!=2 or fields[0] not in FIELDS or fields[1] not in FIELDS[fields[0]]-{"none"}:
                return result
            read[fields[0]]=fields[1]
        return read
    except (OSError,UnicodeError):
        return result


def line(row):
    if (set(row)!=set(ORDER) or row["stage"] not in STAGES or row["driver"] not in DRIVER
            or type(row["accepted"]) is not int or not 0<=row["accepted"]<=5
            or row["save"] not in SAVE or any(row[k] not in v for k,v in FIELDS.items())):
        raise ValueError("invalid fixed diagnostic")
    return "DIAG owner_lua_seam "+" ".join(f"{key}={row[key]}" for key in ORDER)


class Report:
    def __init__(self):
        self.game=None
        self.stage="entry"
        self.driver="not_started"
        self.accepted=0
        self.save="none"
    def input(self,reason,accepted):
        if reason in DRIVER and type(accepted) is int and 0<=accepted<=5:
            self.driver,self.accepted=reason,accepted
    def save_progress(self,phase):
        if phase in SAVE: self.save=phase
    def render(self):
        return line({"stage":self.stage,"driver":self.driver,"accepted":self.accepted,
                     **progress(self.game),"save":self.save})


def reconstruct(path):
    try:
        raw=bounded(path,8192)
        if raw is None: return None
        found=[]
        for row in raw.splitlines():
            if not row.startswith("DIAG owner_lua_seam "): continue
            pairs=row.split(" ")[2:]
            if len(pairs)!=len(ORDER) or any(not re.fullmatch(r"[a-z]+=[a-z_0-9]+",pair,re.ASCII) for pair in pairs):
                return None
            value=dict(pair.split("=",1) for pair in pairs)
            value["accepted"]=int(value["accepted"])
            canon=line(value)
            if row!=canon: return None
            found.append(canon)
        return found[0] if len(found)==1 else None
    except (OSError,ValueError,KeyError,UnicodeError):
        return None


if __name__=="__main__":
    got=reconstruct(Path(sys.argv[1])) if len(sys.argv)==2 else None
    print(got or "DIAG owner_lua_seam supervisor_unobserved")
