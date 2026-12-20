"""Exactly one Minecraft launch in a private display; closed-scope results only."""
from pathlib import Path
import os
import re
import signal
import subprocess
import sys
import time

from drive_local_xvfb import drive, xdo
from one_shot import RUN, canonical, consume_launch, fresh_game, game_child, proc_identity
from verify_scope import verify


def stop_private(process, run, game):
    known=process.poll() is None
    if not known:
        # A prematurely exited wrapper does not grant shutdown privileges over arbitrary PIDs.
        # Only a remaining process in the previously isolated session with both exact run markers.
        for proc in Path("/proc").iterdir():
            if not proc.name.isdecimal(): continue
            try:
                if os.getsid(int(proc.name))!=process.pid: continue
                args=(proc/"cmdline").read_bytes().split(b"\0")
                if os.fsencode("-Dcraftai.live.run="+run) in args and os.fsencode("-Dcraftai.live.game="+str(game)) in args:
                    known=True
                    break
            except (OSError,ValueError):
                continue
    if known:
        # The child is started as its own process group; never signal a name or all Java processes.
        try: os.killpg(process.pid,signal.SIGTERM)
        except ProcessLookupError: return
        until=time.monotonic()+5
        while time.monotonic()<until:
            process.poll()
            try: os.killpg(process.pid,0)
            except ProcessLookupError: return
            time.sleep(.05)
        try: os.killpg(process.pid,signal.SIGKILL)
        except ProcessLookupError: pass
        process.wait(5)


def run_game():
    home, profile, hmc_java=map(Path,sys.argv[1:4])
    run=sys.argv[4]
    display=os.environ.get("DISPLAY","")
    xauthority=Path(os.environ.get("XAUTHORITY",""))
    if (not RUN.fullmatch(run) or not re.fullmatch(r":[0-9]+",display)
            or not all(canonical(p) for p in (home,profile,hmc_java,xauthority))
            or not xauthority.is_file() or profile.resolve().parent.parent.parent.parent!=home/"inputs"
            or profile.name!="neoforge-21.1.267.json" or not profile.is_file()
            or not hmc_java.is_file() or hmc_java.name!="java"
            or not fresh_game(home/"game",home)):
        return "display_preflight"
    game=home/"game"
    hmc=home/"headlessmc.jar"
    java_home=Path(os.environ["JAVA_HOME"])
    if not canonical(hmc) or not hmc.is_file() or not canonical(java_home) or not java_home.is_dir():
        return "display_preflight"
    env={k:os.environ[k] for k in ("PATH","JAVA_HOME")}
    env.update(HOME=str(home), LANG="C.UTF-8", GITHUB_ACTIONS="true", CI="true",
               HMC_FILES_LOCATION=str(home/"hmc"), DISPLAY=display, XAUTHORITY=str(xauthority), LIBGL_ALWAYS_SOFTWARE="1")
    jvm=(" -Djava.awt.headless=true -Xmx3G"
         " -Dcraftai.live.mode=enrichment_owner_physical -Dcraftai.live.owner_physical.explicit=true"
         " -Dcraftai.learning.enrichment.owner_input=true -Dcraftai.learning.enrichment.lua=true"
         " -Dcraftai.live.game="+str(game)+" -Dcraftai.live.run="+run)
    if any(ch.isspace() for ch in str(game)) or not consume_launch(home,run):
        return "display_preflight"
    os.environ["CRAFTAI_OWNER_PHYSICAL_ONE_SHOT"]="approved_local_xvfb"
    began=time.monotonic()
    with (home/"native-client.private").open("xb") as console:
        client=subprocess.Popen([str(hmc_java),"-Dhmc.xvfb.check=true","-jar",str(hmc),"launch","--offline",
                                 "--target","version-file","--jvm",jvm.strip(),str(profile)],
                                env=env,cwd=home,stdin=subprocess.DEVNULL,stdout=console,stderr=console,
                                start_new_session=True)
        try:
            _,start=proc_identity(client.pid)
            def bound(window):
                if client.poll() is not None: return False
                answer=xdo("getwindowpid",window).strip()
                return (answer.isdigit() and len(answer)<=10
                        and game_child(int(answer),client.pid,start,run,game))
            if not drive(game/"owner-physical-control"/"key.request",bound,lambda:client.poll() is None):
                return "window_or_input"
            if client.wait(timeout=max(1,360-(time.monotonic()-began)))!=0:
                return "client_exit"
        finally:
            stop_private(client,run,game)
    if not verify(game,run):
        return "closed_scope_receipt"
    return None


def interrupted(_signal,_frame):
    raise InterruptedError("owner physical supervisor interrupted")


if __name__=="__main__":
    signal.signal(signal.SIGTERM,interrupted)
    signal.signal(signal.SIGINT,interrupted)
    result="launcher_contract"
    try: result=run_game()
    except (OSError,ValueError,KeyError,IndexError,subprocess.SubprocessError): pass
    if result is not None: raise SystemExit("FAIL owner_physical_"+result)
    print("PASS owner_physical_A_B_A_closed_scope_only")
