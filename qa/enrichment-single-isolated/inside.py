"""Synthetic isolation attestation, then the pre-existing real Xvfb/owner input chain."""
import os
from pathlib import Path
import re
import select
import time
import socket
import stat
import subprocess
import sys

WORK=Path("/work")
ENTRY="/observer/qa/enrichment-single-isolated"


def need(value):
    if not value:
        raise ValueError("isolated_runner_boundary")


def check(sample_file,foreign_pid,port,fd,outer_names,mode):
    need(mode=="real-keyless-single")  # Never a credential-bearing launch.
    need(not Path(sample_file).exists() and type(os.getuid()) is int and os.getuid()>0)
    need("MODEL_TEST_CANARY" not in os.environ and not Path("/proc/self/fd",fd).exists())
    foreign=Path("/proc",foreign_pid,"environ")
    try: need(b"MODEL_TEST_CANARY=" not in foreign.read_bytes())
    except (FileNotFoundError,PermissionError,ProcessLookupError): pass
    own_status=Path("/proc/self/status").read_text()
    need("\nCapEff:\t0000000000000000\n" in own_status and "\nNoNewPrivs:\t1\n" in own_status)
    ours=[os.readlink("/proc/self/ns/"+key) for key in ("pid","mnt","net","ipc","uts")]
    outer=outer_names.split(",")
    need(len(outer)==len(ours) and all(a!=b for a,b in zip(ours,outer,strict=True)))
    need(not any(f.split()[1:2]==["00000000"] for f in Path("/proc/net/route").read_text().splitlines()[1:]))
    connected=False
    try:
        with socket.create_connection(("127.0.0.1",int(port)),timeout=.5): connected=True
    except OSError: pass
    need(not connected)
    need(set(p.name for p in Path("/bridge").iterdir())=={"to_game","from_game"})
    need(all(stat.S_ISFIFO(p.lstat().st_mode) and stat.S_IMODE(p.lstat().st_mode)==0o600
             for p in Path("/bridge").iterdir()))
    write_failed=False
    try:
        fd=os.open("/bridge/must_not_be_created",os.O_CREAT|os.O_EXCL|os.O_WRONLY,0o600)
        os.close(fd)
    except OSError: write_failed=True
    need(write_failed)


def admission(run):
    # Ready only after the host checks our actual proc/PID/mount/net identity. No game yet.
    expect=("N0 "+run+" admit\n").encode("ascii")
    flags=os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK|os.O_CLOEXEC
    fd=os.open("/bridge/to_game",flags)
    try:
        need(stat.S_ISFIFO(os.fstat(fd).st_mode))
        got=bytearray()
        deadline=time.monotonic()+26
        while len(got)<len(expect):
            seconds=deadline-time.monotonic()
            need(seconds>0 and select.select([fd],[],[],seconds)[0])
            data=os.read(fd,len(expect)-len(got))
            need(bool(data));got.extend(data)
        need(got==expect)
    finally: os.close(fd)


def main(run,*args):
    need(len(args)==6 and re.fullmatch("[a-f0-9]{16}",run))
    check(*args)
    admission(run)
    staged=WORK/("single-native-isolation-r1."+run[:8])
    need(staged.is_dir() and staged.resolve()==staged)
    env={
        "PATH":"/jdk21/bin:/usr/bin:/usr/sbin","LANG":"C.UTF-8","HOME":str(staged),"JAVA_HOME":"/jdk21",
        "GITHUB_ACTIONS":"true","CI":"true","RUNNER_TEMP":"/work",
        "CRAFTAI_SINGLE_NATIVE_GATE":"review-single-world-single-native-isolation-r1",
    }
    argv=["/usr/bin/xvfb-run","-a","-s","-screen 0 960x600x24 +extension GLX +render -noreset -nolisten tcp",
          "/usr/bin/python3","-B",ENTRY+"/supervisor.py",str(staged),
          str(staged/"inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"),"/jdk25/bin/java",run]
    os.umask(0o077)
    with (staged/"run.private").open("x") as fp: fp.write(f"single-native-isolation-r1 {run}\n")
    return subprocess.run(argv,cwd=staged,env=env,stdin=subprocess.DEVNULL,timeout=350).returncode

if __name__=="__main__":
    try: result=main(*sys.argv[1:])
    except Exception: raise SystemExit("FAIL isolated_inside_boundary_or_xvfb") from None
    raise SystemExit(result)
