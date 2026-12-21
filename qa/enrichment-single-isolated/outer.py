"""Provider-free host. All state and scoring remain outside the game namespace."""
from pathlib import Path
import re
import subprocess
import sys

sys.path.insert(0,str(Path(__file__).resolve().parent.parent/"blind-live-isolation"))
from bridge import Frames, PipeIO, need
from host_assay import GOAL
from safe_tree import directory,root_fd
from close_status import INDEPENDENT, wait_stage

STAGE = "boot"
P = re.compile("[1-9][0-9]{0,15}")
M = re.compile("0|[1-9][0-9]{0,5}")
R = re.compile("[a-z0-9_.-]{1,24}:[a-z0-9_/.-]{1,100}")


def assay(pipe, run, actor):
    frames=Frames(pipe)
    scope=["N1",run]
    need(frames.take(170)==scope+["ready"],"isolated_ready")
    # This run is a deterministic substitute with known visible alias; it is not a model choice.
    need(actor([{"role":"user","content":GOAL}])==("read","s1"),"invalid_local_substitute")
    frames.give(scope+["1","read","s1"])
    row=frames.take(150)
    need(len(row)==9 and row[:4]==scope+["1","current"],"actual_sdk_wire")
    tick,read,recipe,material,qty=row[4:]
    need(P.fullmatch(tick) and M.fullmatch(read) and int(read)<20_000
         and R.fullmatch(recipe) and R.fullmatch(material) and P.fullmatch(qty) and 1<=int(qty)<=64,"actual_sdk_fields")
    # No false read if credentials are missing; this function cannot call a provider.
    frames.give(scope+["2","release"])
    reply=frames.take(22)
    need(len(reply)==5 and reply[:4]==scope+["2","denied"]
         and M.fullmatch(reply[4]) and int(read)<=int(reply[4])<20_000,"native_f7_denial")
    return int(tick),int(read),int(reply[4]),recipe,material,int(qty)


def local_substitute(history):
    need(history==[{"role":"user","content":GOAL}])
    return "read","s1"


def main(enclosure,work,src,j21,j25,run,transaction=None):
    global STAGE
    import fcntl, os, secrets, signal, socket, time
    for p in (enclosure,work,src,j21,j25):
        need(p.is_absolute() and p.resolve()==p and p.is_dir() and not p.is_symlink())
    need(re.fullmatch("[a-f0-9]{16}",run))
    # The canary is synthetic, no provider secrets, and stays outside all mounts.
    d=enclosure.parent
    need(d!=work and d not in work.parents and work not in d.parents)
    need(set(p.name for p in enclosure.iterdir())==
         {"bin","bridge","dev","etc","jdk21","jdk25","lib","lib64","observer","proc","sbin","tmp","usr","work"})
    need(all((enclosure/d).is_symlink() and os.readlink(enclosure/d)=="usr/"+d for d in ("bin","sbin","lib","lib64")))
    sample=d/"outside_canary.private"
    dummy=secrets.token_hex(16)
    with sample.open("x") as f: f.write(dummy)
    fd=os.open(sample,os.O_RDONLY|os.O_NOFOLLOW)
    high=fcntl.fcntl(fd,fcntl.F_DUPFD,198)
    os.close(fd)
    os.set_inheritable(high,True)
    ipc=d/"fifos"
    ipc.mkdir(mode=0o700)
    namespaces=",".join(os.readlink("/proc/self/ns/"+x) for x in ("pid","mnt","net","ipc","uts"))
    clean={"PATH":"/usr/sbin:/usr/bin:/sbin:/bin","LANG":"C.UTF-8","HOME":"/"}
    stage_name="single-native-isolation-r1."+run[:8]
    with (root_fd(work) as work_fd,directory(work_fd,stage_name,"game") as pinned_game,
          socket.socket() as listener, PipeIO(ipc) as broker, (d/"game.private").open("xb") as output):
        listener.bind(("127.0.0.1",0))
        listener.listen(1)
        with socket.create_connection(listener.getsockname(),timeout=2),listener.accept()[0]: pass
        dummy_proc=subprocess.Popen(["/usr/bin/sleep","60"],env=clean|{"MODEL_TEST_CANARY":dummy},close_fds=True,
                                    stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        try:
            for _ in range(100):
                if dummy.encode() in Path("/proc",str(dummy_proc.pid),"environ").read_bytes(): break
                time.sleep(.01)
            else: raise ValueError("positive_control_missing")
            script=Path(__file__).resolve().with_name("namespace.sh")
            args=("/usr/bin/sudo","-n","/usr/bin/unshare","--mount","--pid","--net","--ipc","--uts","--fork","--kill-child",
                  "/bin/bash",str(script),*map(str,(enclosure,work,ipc,src,j21,j25,os.getuid(),os.getgid(),run,
                    sample,dummy_proc.pid,listener.getsockname()[1],high,namespaces,"real-keyless-single")))
            cmd=subprocess.Popen(args,env=clean,close_fds=True,stdin=subprocess.DEVNULL,stdout=output,stderr=output,
                                 start_new_session=True)
            try:
                STAGE="host_kernel_boundary"
                probe=script.with_name("host_attest.py")
                checked=subprocess.run(("/usr/bin/sudo","-n","/usr/bin/python3","-IB",str(probe),
                                       *map(str,(cmd.pid,run,os.getuid(),os.getgid(),enclosure,work,ipc,src,j21,j25,high))),
                                       env=clean,check=True,timeout=22,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,
                                       stdin=subprocess.DEVNULL,close_fds=True)
                need(checked.stdout==("BOUNDARY_READY "+run+"\n").encode("ascii") and cmd.poll() is None)
                Frames(broker).give(["N0",run,"admit"])
                STAGE="isolated_native_ipc"
                evidence=assay(broker,run,local_substitute if transaction is None else transaction.start)
                STAGE="native_close"
                outcome=wait_stage(cmd)
                if outcome:
                    STAGE=outcome
                    raise ValueError("isolated_supervisor_failed")
            finally:
                if cmd.poll() is None:
                    os.killpg(cmd.pid,signal.SIGTERM)
                    try: cmd.wait(timeout=15)
                    except subprocess.TimeoutExpired:
                        os.killpg(cmd.pid,signal.SIGKILL)
                        cmd.wait(timeout=10)
        finally:
            dummy_proc.terminate()
            dummy_proc.wait(timeout=5)
            os.close(high)
        def independent(phase):
            global STAGE
            STAGE=INDEPENDENT.get(phase,"independent_unclassified")
        independent("none")
        from closeout import closeout_fd,for_report
        closed=closeout_fd(pinned_game,run,independent)
        STAGE="independent_wire_binding"
        result=for_report(closed,evidence)|{"runner_process_isolation_verified":True}
        if transaction is not None:
            STAGE="primary_final_witness"
            result=result|transaction.finish(evidence,result)
            result["model_calls"]=2
        import json
        print(json.dumps(result,sort_keys=True,separators=(",",":")))



if __name__=="__main__":
    try:
        need(len(sys.argv)==7)
        main(*map(Path,sys.argv[1:6]),sys.argv[6])
    except Exception:
        print("FAIL single_native stage="+STAGE,file=sys.stderr)
        raise SystemExit(1) from None
