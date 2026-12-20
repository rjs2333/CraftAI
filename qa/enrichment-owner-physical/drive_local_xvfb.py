"""Write real desktop input only to the unique Minecraft window on this isolated Xvfb display."""
import os
from pathlib import Path
import re
import stat
import subprocess
import time

REQUEST = re.compile(r"([1-9][0-9]?) (key|escape|tab|accept|withdraw|click ([0-9]{1,4}) ([0-9]{1,4}))\n", re.ASCII)
# A1 closes and cancels before explicit confirmation; B and A2 each confirm once.
EXPECTED = ("key", "escape", "key", "click", "key", "click", "key", "click", "key", "click")


def xdo(*args):
    return subprocess.run(["xdotool", *args], timeout=5, check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout


def drive(path, bound, alive=lambda:True, trace=lambda _reason,_count:None, expected=EXPECTED, alternate=None):
    if os.environ.get("CRAFTAI_OWNER_PHYSICAL_ONE_SHOT") != "approved_local_xvfb" or not re.fullmatch(r":[0-9]+", os.environ.get("DISPLAY", "")):
        trace("display_preflight",0)
        return False
    if not path.is_absolute() or path.is_symlink():
        trace("unsafe_request_path",0)
        return False
    plans=(expected,) if alternate is None else (expected,alternate)
    deadline, seq = time.monotonic()+270, 0
    while time.monotonic()<deadline and alive():
        if not path.is_file():
            time.sleep(.05)
            continue
        if path.is_symlink():
            trace("unsafe_request_path",seq)
            return False
        trace("io_or_x11",seq)
        fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as f:
            if not stat.S_ISREG(os.fstat(f.fileno()).st_mode):
                trace("unsafe_request_path",seq)
                return False
            request=REQUEST.fullmatch(f.read(65).decode("ascii"))
        if request is None:
            trace("bad_request",seq)
            return False
        n, action = int(request[1]), request[2].split(" ")[0]
        if n == seq:
            time.sleep(.05)
            continue
        plans=tuple(order for order in plans if len(order)>seq and order[seq]==action)
        if n != seq+1 or not plans:
            trace("request_order",seq)
            return False
        try:
            ids = xdo("search", "--onlyvisible", "--name", r"^Minecraft").splitlines()
        except subprocess.CalledProcessError as missing:
            if missing.returncode!=1: raise
            try: geometry=xdo("getdisplaygeometry").strip()
            except (OSError,subprocess.SubprocessError):
                trace("x11_display_unavailable",seq)
                return False
            trace("window_lookup_empty" if geometry=="960 600" else "x11_display_geometry",seq)
            return False
        if len(ids)!=1 or not ids[0].isdigit():
            trace("no_window" if not ids else "multiple_windows" if len(ids)>1 else "invalid_window_id",seq)
            return False
        window = ids[0]
        if not bound(window):
            trace("window_unbound",seq)
            return False
        xdo("windowfocus", "--sync", window)
        if xdo("getwindowfocus").strip()!=window:
            trace("wrong_focus",seq)
            return False
        if not bound(window):
            trace("window_binding_lost",seq)
            return False
        if action == "key":
            xdo("key", "--clearmodifiers", "ctrl+shift+F8")
        elif action == "tab":
            xdo("key", "--clearmodifiers", "Tab")
        elif action == "accept":
            xdo("key", "--clearmodifiers", "Return")
        elif action == "withdraw":
            xdo("key", "--clearmodifiers", "ctrl+shift+F7")
        elif action == "escape":
            xdo("key", "--clearmodifiers", "Escape")
        else:
            xx, yy = int(request[3]),int(request[4])
            if not (0 < xx < 960 and 0 < yy < 600):
                trace("click_bounds",seq)
                return False
            xdo("mousemove", "--window", window, str(xx), str(yy), "click", "1")
        seq += 1
        if any(seq==len(order) for order in plans):
            trace("complete",seq)
            return True
    trace(("next_request_timeout" if seq else "zero_request_timeout") if alive() else "wrapper_exited",seq)
    return False

# Import-only: no standalone process can direct keyboard input with a display string alone.
