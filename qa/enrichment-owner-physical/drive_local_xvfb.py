"""Write real desktop input only to the unique Minecraft window on this isolated Xvfb display."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time

REQUEST = re.compile(r"([1-9][0-9]?) (key|escape|click ([0-9]{1,4}) ([0-9]{1,4}))\n", re.ASCII)
# A1 closes and cancels before explicit confirmation; B and A2 each confirm once.
EXPECTED = ("key", "escape", "key", "click", "key", "click", "key", "click", "key", "click")


def xdo(*args):
    return subprocess.run(["xdotool", *args], timeout=5, check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout


def drive(path):
    if os.environ.get("CRAFTAI_OWNER_PHYSICAL_ONE_SHOT") != "approved_local_xvfb" or not re.fullmatch(r":[0-9]+", os.environ.get("DISPLAY", "")):
        return False
    if not path.is_absolute() or path.is_symlink():
        return False
    deadline, seq = time.monotonic()+270, 0
    while time.monotonic()<deadline:
        if not path.is_file():
            time.sleep(.05)
            continue
        if path.is_symlink():
            return False
        request = REQUEST.fullmatch(path.read_text()[:65])
        if request is None:
            return False
        n, action = int(request[1]), request[2].split(" ")[0]
        if n == seq:
            time.sleep(.05)
            continue
        if n != seq+1 or action != EXPECTED[seq]:
            return False
        ids = xdo("search", "--onlyvisible", "--name", r"^Minecraft").splitlines()
        if len(ids)!=1 or not ids[0].isdigit():
            return False
        window = ids[0]
        xdo("windowfocus", "--sync", window)
        if action == "key":
            xdo("key", "--clearmodifiers", "ctrl+shift+F8")
        elif action == "escape":
            xdo("key", "--clearmodifiers", "Escape")
        else:
            xx, yy = int(request[3]),int(request[4])
            if not (0 < xx < 960 and 0 < yy < 600):
                return False
            xdo("mousemove", "--window", window, str(xx), str(yy), "click", "1")
        seq += 1
        if seq == len(EXPECTED):
            return True
    return False


if __name__=="__main__":
    ok=False
    try: ok=drive(Path(sys.argv[1]))
    except (OSError, ValueError, subprocess.SubprocessError, UnicodeError, IndexError): pass
    print("PASS real_xvfb_input_delivered" if ok else "FAIL owner_physical_input_driver")
    sys.exit(0 if ok else 1)
