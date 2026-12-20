"""Exactly one Minecraft launch in a private display; closed-scope results only."""
from pathlib import Path
import hashlib
import os
from itertools import islice
import re
import signal
import subprocess
import sys
import time

from drive_local_xvfb import drive, xdo
from one_shot import RUN, canonical, consume_launch, fresh_game, game_child, proc_identity
from verify_scope import verify
from stage_diag import phase_probe, log_probe, line


STAGE_DIGESTS={
    "worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar":"e49c66f4b804b122427adcb55c1d80fb7f112012d7d702252eebb3548ca863a2",
    "craftai-locator-owner-physical-witness.jar":"7b2f72362033cb7a68618edbc309b821a8c8ac3609ff67113ea28c15338cb5bf",
    "Mekanism-1.21.1-10.7.19.85.jar":"004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43",
    "mineai-0.1.4-neoforge-1.21.1.jar":"192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969",
}


def stage_hashes(game):
    try:
        mods=game/"mods"
        if not canonical(mods) or {q.name for q in mods.iterdir()}!=set(STAGE_DIGESTS) or len(STAGE_DIGESTS)!=4:
            return False
        for name,expected in STAGE_DIGESTS.items():
            p=mods/name
            if (not re.fullmatch(r"[a-f0-9]{64}",expected) or not canonical(p) or not p.is_file()
                    or not 1<=p.stat().st_size<=96*1024*1024):
                return False
            with p.open("rb") as f:
                if hashlib.file_digest(f,"sha256").hexdigest()!=expected: return False
        return True
    except (OSError,ValueError):
        return False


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


def launcher_child(pid,leader,start,identity=proc_identity):
    if pid==leader: return False
    node=pid
    try:
        for _ in range(16):
            parent,born=identity(node)
            if node==leader: return born==start
            if parent<=1 or parent==node: return False
            node=parent
    except (OSError,ValueError,IndexError): pass
    return False


def java_child(pid,leader,start,pinned,identity=proc_identity,exe_stat=None,session=os.getsid):
    """Independent diagnostic only: exact Java 21 executable in this launcher's fresh session."""
    if not launcher_child(pid,leader,start,identity): return False
    if exe_stat is None: exe_stat=lambda p:(Path("/proc")/str(p)/"exe").stat()
    try:
        if session(pid)!=leader: return False
        before=identity(pid)
        actual=exe_stat(pid)
        return ((actual.st_dev,actual.st_ino)==pinned and identity(pid)==before
                and launcher_child(pid,leader,start,identity))
    except (OSError,ValueError,IndexError): return False


def child_seen_from(leader,start,run,game,pinned):
    """Look only at the launcher's own bounded process tree; never scan unrelated cmdlines."""
    queue=[leader]
    visited=set()
    argv_seen=exec_seen=False
    while queue and len(visited)<24:
        p=queue.pop(0)
        if p in visited: continue
        visited.add(p)
        if p!=leader:
            if not launcher_child(p,leader,start): continue
            argv_seen=argv_seen or game_child(p,leader,start,run,game)
            exec_seen=exec_seen or java_child(p,leader,start,pinned)
            if argv_seen and exec_seen: break
        try:
            for t in islice((Path("/proc")/str(p)/"task").iterdir(),24):
                with (t/"children").open("rb") as f:
                    data=f.read(257)
                if len(data)>256: continue  # no partial numeric PID
                queue.extend(int(x) for x in data.split() if x.isdigit() and int(x)>1)
                if len(queue)>=24: break
        except OSError:
            continue
    return argv_seen,exec_seen


def run_game():
    global reported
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
    if not stage_hashes(game): return "stage_digest_missing"
    hmc=home/"headlessmc.jar"
    java_home=Path(os.environ["JAVA_HOME"])
    if not canonical(hmc) or not hmc.is_file() or not canonical(java_home) or not java_home.is_dir():
        return "display_preflight"
    java=java_home/"bin"/"java"
    if not canonical(java) or not java.is_file() or java==hmc_java:
        return "display_preflight"
    j=java.stat()
    w=hmc_java.stat()
    pinned=(j.st_dev,j.st_ino)
    if pinned==(w.st_dev,w.st_ino): return "display_preflight"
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
    logfile=home/"native-client.private"
    with logfile.open("xb") as console:
        try: client=subprocess.Popen([str(hmc_java),"-Dhmc.xvfb.check=true","-jar",str(hmc),"launch","--offline",
                                 "--target","version-file","--jvm",jvm.strip(),str(profile)],
                                env=env,cwd=home,stdin=subprocess.DEVNULL,stdout=console,stderr=console,
                                start_new_session=True)
        except OSError:
            return "launch_exec_error"
        reason,count,child,exe,next_sample="not_started",0,False,False,0.0
        def trace(why,accepted):
            nonlocal reason,count
            reason,count=why,accepted
        try:
            _,start=proc_identity(client.pid)
            def alive():
                nonlocal child,exe,next_sample
                if client.poll() is not None: return False
                now=time.monotonic()
                if not (child and exe) and now>=next_sample:
                    next_sample=now+1.0
                    argv_seen,exec_seen=child_seen_from(client.pid,start,run,game,pinned)
                    child=child or argv_seen
                    exe=exe or exec_seen
                return True
            def bound(window):
                if client.poll() is not None: return False
                answer=xdo("getwindowpid",window).strip()
                nonlocal child
                same=(answer.isdigit() and len(answer)<=10
                      and game_child(int(answer),client.pid,start,run,game))
                child=child or same
                return same
            if not drive(game/"owner-physical-control"/"key.request",bound,alive,trace):
                return "window_or_input"
            if client.wait(timeout=max(1,360-(time.monotonic()-began)))!=0:
                return "client_exit"
        finally:
            try: stop_private(client,run,game)
            finally:
                phase,world,side=phase_probe(game/"owner-physical-phase.private")
                out,err,full=log_probe(logfile)
                print(line(reason,count,child,phase,world,java_exec=exe,mod_sidecar=side,mod_out=out,
                           mod_err=err,log_complete=full))
                reported=True
    if not verify(game,run):
        return "closed_scope_receipt"
    return None


def interrupted(_signal,_frame):
    raise InterruptedError("owner physical supervisor interrupted")


if __name__=="__main__":
    signal.signal(signal.SIGTERM,interrupted)
    signal.signal(signal.SIGINT,interrupted)
    result="launcher_contract"
    reported=False
    try: result=run_game()
    except (OSError,ValueError,KeyError,IndexError,subprocess.SubprocessError): pass
    if result is not None:
        if not reported: print(line(result,0,False,"none",0))
        raise SystemExit("FAIL owner_physical_"+result)
    print("PASS owner_physical_A_B_A_closed_scope_only")
