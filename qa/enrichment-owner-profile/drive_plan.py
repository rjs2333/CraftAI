"""Private new-window plan; standalone execution does not send input."""
import os
from pathlib import Path
import sys

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"enrichment-owner-physical"))
try:
    from drive_local_xvfb import drive, xdo
    from one_shot import RUN, canonical, proc_identity
    from run_display import launcher_child, stop_private
finally:
    sys.path.pop(0)

EXPECTED=("key","escape","key","accept","withdraw")
VIA_TAB=("key","escape","key","tab","accept","withdraw")
MODE=b"-Dcraftai.live.mode=enrichment_owner_profile_witness"
FLAGS=(MODE,b"-Dcraftai.live.owner_profile_witness.explicit=true",b"-Dcraftai.learning.enrichment.owner_input=true",
       b"-Dcraftai.learning.enrichment.lua=true")


def child_exact(pid,launcher,start,run,game,identity=proc_identity,session=os.getsid,argv=None):
    if not RUN.fullmatch(run) or not canonical(game) or not launcher_child(pid,launcher,start,identity):
        return False
    try:
        if session(pid)!=launcher: return False
        before=identity(pid)
        if argv is None:
            with (Path("/proc")/str(pid)/"cmdline").open("rb") as source:
                raw=source.read(131073)
            if len(raw)>131072 or not raw.endswith(b"\0"): return False
            a=raw.split(b"\0")
        else:
            a=argv(pid)
        wanted=(*FLAGS,os.fsencode("-Dcraftai.live.run="+run),os.fsencode("-Dcraftai.live.game="+str(game)))
        # Distinct Java -D arguments for the same key can override one another.
        # A bare -Dkey also defines the key (with an empty value).
        for exact in wanted:
            key=exact.partition(b"=")[0]
            if [arg for arg in a if arg.partition(b"=")[0]==key]!=[exact]:
                return False
        return (b"launch" not in a and b"--offline" not in a
                and identity(pid)==before and launcher_child(pid,launcher,start,identity))
    except (OSError,ValueError,IndexError):
        return False


def window_binder(launcher,start,run,game,alive):
    pinned_window=None
    def bound(window):
        nonlocal pinned_window
        if not alive() or (pinned_window is not None and window!=pinned_window): return False
        v=xdo("getwindowpid",window).strip()
        if not (v.isdigit() and len(v)<=10 and child_exact(int(v),launcher,start,run,game)): return False
        pinned_window=window
        return True
    return bound


def drive_seam(path,bound,alive,trace):
    # In production this callback is built only by the private supervisor. Test may inject a stub.
    return drive(path,bound,alive,trace,EXPECTED,VIA_TAB)
