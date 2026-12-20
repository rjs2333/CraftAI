"""Sanitized optional diagnosis. Not an authorization, scope, or publish signal."""
import os
import re
import stat
import sys
from pathlib import Path

PHASES=frozenset(("none","mod_ready","client_tick","title_ready","world_requested","server_online",
                  "human_online","station_staged","native_body_online","client_body_online",
                  "aim_seeded","target_in_crosshair","dialog_visible","no_scope_verified",
                  "fresh_scope_verified","client_close_started","local_disconnect_returned","scope_closed",
                  "server_stopped","client_close_returned","a1_lock_acquired","b_clone_ready"))
DRIVER=frozenset(("not_started","io_or_x11","display_preflight","unsafe_request_path","bad_request",
                  "request_order","window_lookup_empty","x11_display_unavailable","x11_display_geometry","no_window","multiple_windows","invalid_window_id","window_unbound",
                  "wrong_focus","window_binding_lost","click_bounds","zero_request_timeout",
                  "next_request_timeout","wrapper_exited","complete","launch_exec_error","launcher_contract",
                  "stage_digest_missing","supervisor_missing"))
REQUEST_COUNT=range(11)
SAFE=re.compile(r"DIAG owner_physical reason=([a-z_]+) accepted=([0-9]{1,2}) child=([01]) java_exec=([01]) mod_sidecar=([01]) mod_out=([01]) mod_err=([01]) log_complete=([01]) phase=([a-z_]+) world=([012])",re.ASCII)


def read_safe(path,limit):
    fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as f:
        if not stat.S_ISREG(os.fstat(f.fileno()).st_mode): return None
        raw=f.read(limit+1)
    if len(raw)>limit: return None
    return raw.decode("ascii")


def phase_probe(path):
    try:
        raw=read_safe(path,2048)
        if raw is None or not raw.endswith("\n"): return "none",0,False
        seen=set()
        answer="none",0
        for row in raw.splitlines():
            pieces=row.split(" ")
            if len(pieces)!=2 or pieces[0] not in ("0","1","2") or pieces[1] not in PHASES-{"none"}:
                return "none",0,False
            key=int(pieces[0]),pieces[1]
            if key in seen or key[0]<answer[1]: return "none",0,False
            seen.add(key)
            answer=key[1],key[0]
        return *answer,(0,"mod_ready") in seen
    except (OSError,UnicodeError):
        return "none",0,False


def latest(path):
    return phase_probe(path)[:2]


OUT=b"CRAFTAI_OWNER_R2_MOD_READY_STDOUT"
ERR=b"CRAFTAI_OWNER_R2_MOD_READY_STDERR"


def log_probe(path,limit=8*1024*1024):
    """Return booleans only, even for logs with native binary or non-ASCII payload."""
    try:
        fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as f:
            if not stat.S_ISREG(os.fstat(f.fileno()).st_mode): return False,False,False
            raw=f.read(limit+1)
        full=len(raw)<=limit
        whole=raw[:limit]
        whole=whole[:whole.rfind(b"\n")+1]
        def seen(token):
            return re.search(rb"(?<![A-Za-z0-9_])"+token+rb"(?![A-Za-z0-9_])",whole) is not None
        return seen(OUT),seen(ERR),full
    except OSError:
        return False,False,False


def line(reason,count,child,phase,world,*,java_exec=False,mod_sidecar=False,mod_out=False,mod_err=False,log_complete=False):
    if (reason not in DRIVER or type(count) is not int or count not in REQUEST_COUNT
            or any(type(v) is not bool for v in (child,java_exec,mod_sidecar,mod_out,mod_err,log_complete)) or phase not in PHASES
            or type(world) is not int or world not in (0,1,2)):
        raise ValueError("invalid diagnostic fields")
    return (f"DIAG owner_physical reason={reason} accepted={count} child={int(child)}"
            f" java_exec={int(java_exec)} mod_sidecar={int(mod_sidecar)} mod_out={int(mod_out)} mod_err={int(mod_err)}"
            f" log_complete={int(log_complete)} phase={phase} world={world}")


def recover(path):
    try:
        raw=read_safe(path,16384)
        if raw is None: return None
        candidates=[]
        for s in raw.splitlines():
            if not s.startswith("DIAG owner_physical "): continue
            fields=SAFE.fullmatch(s)
            if fields is None: return None
            reason,n,child,exe,side,out,err,full,phase,world=fields.groups()
            verified=line(reason,int(n),child=="1",phase,int(world),java_exec=exe=="1",mod_sidecar=side=="1",
                          mod_out=out=="1",mod_err=err=="1",log_complete=full=="1")
            if verified!=s: return None
            candidates.append(verified)
        return candidates[0] if len(candidates)==1 else None
    except (OSError,ValueError,UnicodeError):
        return None


if __name__=="__main__":
    got=recover(Path(sys.argv[1])) if len(sys.argv)==2 else None
    print(got or line("supervisor_missing",0,False,"none",0))
