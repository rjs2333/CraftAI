"""Dormant thin-world reviewer lane. No event, CI, credential, or general desktop launch."""
import hashlib
import json
import os
from pathlib import Path
import re
import signal
import stat
import subprocess
import sys
import time

from drive_plan import canonical, drive_seam, proc_identity, stop_private, window_binder
from verify_save import closeout

PINS={
    "worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar":"141434106334fed03f4ade654a3e34de64dc133cfee65626f2dac08c77bb0b5c",
    "craftai-locator-owner-lua-seam-witness.jar":"b84efb83c7369a67638f7220d1cadb29dcac0c26ecac9ba276a45a47d63af1ed",
    "Mekanism-1.21.1-10.7.19.85.jar":"004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43",
    "mineai-0.1.4-neoforge-1.21.1.jar":"192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969",
}
HMC="a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a"


def exact(file,digest):
    if not canonical(file) or not file.is_file() or not 1<=file.stat().st_size<=96*1024*1024:
        return False
    with file.open("rb") as source:
        return hashlib.file_digest(source,"sha256").hexdigest()==digest


def claim(home,run):
    token=home/"run.private"
    fd=os.open(token,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as fp:
        s=os.fstat(fp.fileno())
        if (not stat.S_ISREG(s.st_mode) or s.st_uid!=os.getuid() or stat.S_IMODE(s.st_mode)!=0o600
                or not 0<=time.time()-s.st_mtime<=60
                or fp.read(40)!=f"owner-lua-seam-v1 {run}\n".encode("ascii")): return False
    (home/"claimed.private").mkdir(mode=0o700)
    return True


def run_once(argv):
    if len(argv)!=4 or os.environ.get("CRAFTAI_OWNER_LUA_SEAM_GATE")!="review-single-world-v1": return None
    home,profile,launcher=map(Path,argv[:3])
    run=argv[3]
    display=os.environ.get("DISPLAY","")
    auth=Path(os.environ.get("XAUTHORITY",""))
    runner=Path(os.environ.get("RUNNER_TEMP",""))
    java_home=Path(os.environ.get("JAVA_HOME",""))
    if (not re.fullmatch(r":[0-9]+",display) or not re.fullmatch(r"[a-f0-9]{16}",run)
        or not re.fullmatch(r"owner-lua-seam\.[A-Za-z0-9]{8}",home.name) or home.parent!=runner
        or not all(canonical(p) for p in (home,runner,profile,launcher,auth,java_home))
        or any(c.isspace() for c in str(home)) or not home.is_dir() or home.stat().st_uid!=os.getuid()
        or stat.S_IMODE(home.stat().st_mode)!=0o700 or not auth.is_file()
        or profile!=home/"inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
        or not profile.is_file() or not launcher.is_file() or launcher.name!="java"):
        return None
    game=home/"game"
    hmc=home/"headlessmc.jar"
    if (not game.is_dir() or not canonical(game) or {p.name for p in game.iterdir()}!={"mods","options.txt"}
        or not canonical(game/"mods") or not canonical(game/"options.txt") or not (game/"options.txt").is_file()
        or {p.name for p in (game/"mods").iterdir()}!=set(PINS) or not exact(hmc,HMC)):
        return None
    if not all(exact(game/"mods"/name,sha) for name,sha in PINS.items()): return None
    with profile.open("rb") as fp:
        raw=fp.read(262145)
    if len(raw)>262144: return None
    p=json.loads(raw)
    if (p["id"],p["inheritsFrom"],p["mainClass"])!=("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher"):
        return None
    if not claim(home,run): return None
    env={k:os.environ[k] for k in ("PATH","JAVA_HOME")}
    env.update(HOME=str(home),LANG="C.UTF-8",GITHUB_ACTIONS="true",CI="true",
               HMC_FILES_LOCATION=str(home/"hmc"),DISPLAY=display,XAUTHORITY=str(auth),LIBGL_ALWAYS_SOFTWARE="1")
    jvm=("-Djava.awt.headless=true -Xmx3G -Dcraftai.live.mode=enrichment_owner_lua_seam "
         "-Dcraftai.live.owner_lua_seam.explicit=true -Dcraftai.learning.enrichment.owner_input=true "
         "-Dcraftai.learning.enrichment.lua=true -Dcraftai.live.game="+str(game)+" -Dcraftai.live.run="+run)
    os.environ["CRAFTAI_OWNER_PHYSICAL_ONE_SHOT"]="approved_local_xvfb" # used only by the unchanged private driver
    with (home/"native-client.private").open("xb") as out:
        process=subprocess.Popen([str(launcher),"-Dhmc.xvfb.check=true","-jar",str(hmc),"launch",
                                  "--offline","--target","version-file","--jvm",jvm,str(profile)],
                                 env=env,cwd=home,stdin=subprocess.DEVNULL,stdout=out,stderr=out,start_new_session=True)
        try:
            _,start=proc_identity(process.pid)
            def alive(): return process.poll() is None
            if not drive_seam(game/"owner-lua-control"/"key.request",
                              window_binder(process.pid,start,run,game,alive),alive,lambda _r,_n:None):
                return None
            if process.wait(timeout=60)!=0: return None
        finally: stop_private(process,run,game)
    return closeout_or_denied(game,run)


def closeout_or_denied(game,run):
    # Malformed native NBT/codec failures must never print a private traceback.
    try: return closeout(game,run)
    except Exception: return None


def interrupted(_signum,_frame):
    raise InterruptedError("seam reviewer stopped")


if __name__=="__main__":
    signal.signal(signal.SIGINT,interrupted)
    signal.signal(signal.SIGTERM,interrupted)
    try: result=run_once(sys.argv[1:])
    except Exception:
        result=None
    if result is None: raise SystemExit("FAIL owner_lua_seam_review")
    print(json.dumps(result,sort_keys=True,separators=(",",":")))
