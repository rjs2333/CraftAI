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
from closeout import closeout

sys.path.insert(0,str(Path(__file__).resolve().parent.parent/"enrichment-owner-lua-seam"))
try:
    from seam_diag import Report,FIELDS,reconstruct
finally:
    sys.path.pop(0)
FIELDS["ui"].add("withdrawal_key_seen")
FIELDS["fixture"].update({"native_input_fence","native_withdrawal_input","short_owner_window","withdrawal_competing_cause","unconfirmed_competing_cause"})

PINS={
    "craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar":"c637f27e0b0fdffb6b0da6832c3c396389a78ae3e37010d147b787cefd8ab079",
    "craftai-owner-profile-observation-witness.jar":"9fdeb5a13b5b94b1c4b7d0897946b2665d4eed4f04a230b03793209097c288de",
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
    if not canonical(home) or not re.fullmatch(r"owner-native-profile-r1\.[A-Za-z0-9]{8}",home.name) or not re.fullmatch(r"[a-f0-9]{16}",run):
        return False
    token=home/"run.private"
    fd=os.open(token,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as fp:
        s=os.fstat(fp.fileno())
        if (not stat.S_ISREG(s.st_mode) or s.st_uid!=os.getuid() or stat.S_IMODE(s.st_mode)!=0o600
                or not 0<=time.time()-s.st_mtime<=60
                or fp.read(65)!=f"owner-native-profile-r1 {run}\n".encode("ascii")): return False
    (home/"claimed.private").mkdir(mode=0o700)
    return True


def run_once(argv,report=None):
    if report is None: report=Report()
    if len(argv)!=4 or os.environ.get("CRAFTAI_OWNER_PROFILE_GATE")!="review-single-world-owner-native-profile-r1": return None
    report.stage="preflight"
    home,profile,launcher=map(Path,argv[:3])
    run=argv[3]
    display=os.environ.get("DISPLAY","")
    auth=Path(os.environ.get("XAUTHORITY",""))
    runner=Path(os.environ.get("RUNNER_TEMP",""))
    java_home=Path(os.environ.get("JAVA_HOME",""))
    if (not re.fullmatch(r":[0-9]+",display) or not re.fullmatch(r"[a-f0-9]{16}",run)
        or not re.fullmatch(r"owner-native-profile-r1\.[A-Za-z0-9]{8}",home.name) or home.parent!=runner
        or not all(canonical(p) for p in (home,runner,profile,launcher,auth,java_home))
        or any(c.isspace() for c in str(home)) or not home.is_dir() or home.stat().st_uid!=os.getuid()
        or stat.S_IMODE(home.stat().st_mode)!=0o700 or not auth.is_file()
        or profile!=home/"inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
        or not profile.is_file() or not launcher.is_file() or launcher.name!="java"):
        return None
    game=home/"game"
    report.stage="pins"
    hmc=home/"headlessmc.jar"
    if (not game.is_dir() or not canonical(game) or {p.name for p in game.iterdir()}!={"mods","options.txt"}
        or not canonical(game/"mods") or not canonical(game/"options.txt") or not (game/"options.txt").is_file()
        or {p.name for p in (game/"mods").iterdir()}!=set(PINS) or not exact(hmc,HMC)):
        return None
    if not all(exact(game/"mods"/name,sha) for name,sha in PINS.items()): return None
    report.stage="profile"
    with profile.open("rb") as fp:
        raw=fp.read(262145)
    if len(raw)>262144: return None
    p=json.loads(raw)
    if (p["id"],p["inheritsFrom"],p["mainClass"])!=("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher"):
        return None
    report.stage="claim"
    if not claim(home,run): return None
    report.game=game
    env={k:os.environ[k] for k in ("PATH","JAVA_HOME")}
    env.update(HOME=str(home),LANG="C.UTF-8",GITHUB_ACTIONS="true",CI="true",
               HMC_FILES_LOCATION=str(home/"hmc"),DISPLAY=display,XAUTHORITY=str(auth),LIBGL_ALWAYS_SOFTWARE="1")
    jvm=("-Djava.awt.headless=true -Xmx3G -Dcraftai.live.mode=enrichment_owner_profile_witness "
         "-Dcraftai.live.owner_profile_witness.explicit=true "
         "-Dcraftai.learning.enrichment.owner_input=true "
         "-Dcraftai.learning.enrichment.lua=true -Dcraftai.live.game="+str(game)+" -Dcraftai.live.run="+run)
    os.environ["CRAFTAI_OWNER_PHYSICAL_ONE_SHOT"]="approved_local_xvfb" # used only by the unchanged private driver
    report.stage="spawn"
    with (home/"native-client.private").open("xb") as out:
        process=subprocess.Popen([str(launcher),"-Dhmc.xvfb.check=true","-jar",str(hmc),"launch",
                                  "--offline","--target","version-file","--jvm",jvm,str(profile)],
                                 env=env,cwd=home,stdin=subprocess.DEVNULL,stdout=out,stderr=out,start_new_session=True)
        try:
            report.stage="input"
            _,start=proc_identity(process.pid)
            def alive(): return process.poll() is None
            accepted=[]
            def observe(reason,count):
                report.input(reason,count)
                if reason=="complete": accepted.append(count)
            if not drive_seam(game/"owner-lua-control"/"key.request",
                              window_binder(process.pid,start,run,game,alive),alive,observe):
                return None
            if accepted not in ([5],[6]): return None
            report.stage="client_wait"
            if process.wait(timeout=60)!=0:
                report.stage="client_exit"
                return None
        finally: stop_private(process,run,game)
    report.stage="save_readback"
    result=closeout_or_denied(game,run,report.save_progress) if input_closeout(game,accepted[0]) else None
    if result is not None: report.stage="complete"
    return result


def private_token(path,maximum):
    if not canonical(path): return None
    fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as f:
        meta=os.fstat(f.fileno())
        if not stat.S_ISREG(meta.st_mode) or meta.st_uid!=os.getuid() or stat.S_IMODE(meta.st_mode)!=0o600:
            return None
        raw=f.read(maximum+1)
    if len(raw)>maximum or not raw.endswith(b"\n"): return None
    return raw


def input_closeout(game,accepted):
    if type(accepted) is not int or accepted not in {5,6}: return False
    try:
        if private_token(game/"owner-lua-control"/"key.request",64)!=f"{accepted} withdraw\n".encode("ascii"):
            return False
        raw=private_token(game/"owner-lua-phase.private",4096)
        if raw is None: return False
        lines=raw.decode("ascii").splitlines()
        ui=[row for row in lines if row.startswith("ui ")]
        expected=["ui body_client_ack","ui cancel_dialog_seen","ui cancelled_gui","ui confirm_dialog_seen"]
        if accepted==6: expected+=["ui focus_input_requested"]
        expected+=["ui yes_focus_verified","ui approve_input_requested","ui approve_key_received",
                   "ui withdrawal_input_requested","ui withdrawal_key_seen"]
        return ui==expected and not any(row.startswith("fixture ") for row in lines)
    except (OSError,ValueError,RuntimeError,UnicodeError):
        return False


def closeout_or_denied(game,run,observe=lambda _phase:None):
    # Malformed native NBT/codec failures must never print a private traceback.
    try: return closeout(game,run,observe)
    except Exception: return None


def interrupted(_signum,_frame):
    raise InterruptedError("seam reviewer stopped")


if __name__=="__main__":
    if len(sys.argv)==3 and sys.argv[1]=="diagnose":
        print(reconstruct(Path(sys.argv[2])) or "DIAG owner_native_profile supervisor_unobserved")
        raise SystemExit(0)
    signal.signal(signal.SIGINT,interrupted)
    signal.signal(signal.SIGTERM,interrupted)
    report=Report()
    try: result=run_once(sys.argv[1:],report)
    except Exception:
        result=None
    if result is None:
        print(report.render())
        raise SystemExit("FAIL owner_native_profile_review")
    print(json.dumps(result,sort_keys=True,separators=(",",":")))
