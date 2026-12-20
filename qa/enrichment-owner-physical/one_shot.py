"""Fail-closed GitHub event and child-window identity checks. No game starts here."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import stat

BRANCH="qa/mekanism-enrichment-owner-physical-close-r3"
REF="refs/heads/"+BRANCH
REPO="rjs2333/CraftAI"
EMPTY="0"*40
PARENT="2b98853159b62cc90d439ba3a9a20c6a49d92ad9"
PARENT_TREE="84781792aa65eea53a6c2cf2faaea5321bc98def"
NEW={
    ".github/workflows/mekanism-enrichment-owner-physical-close-r3.yml",
    "qa/enrichment-owner-physical/DIAGNOSE.zh-CN.md",
    "qa/enrichment-owner-physical/one_shot.py",
    "qa/enrichment-owner-physical/run-ci.sh",
    "qa/enrichment-owner-physical/run_display.py",
    "qa/enrichment-owner-physical/src/craftai/locatorowner/OwnerPhysicalFixture.java",
    "qa/enrichment-owner-physical/stage_diag.py",
    "qa/enrichment-owner-physical/test_offline.py",
    "qa/enrichment-owner-physical/test_one_shot.py",
    "qa/enrichment-owner-physical/verify_scope.py",
}
SHA=re.compile(r"[a-f0-9]{40}",re.ASCII)
RUN=re.compile(r"[a-f0-9]{16}",re.ASCII)


def exact_event(env, event):
    if type(event) is not dict or type(event.get("repository")) is not dict:
        return False
    sha=env.get("GITHUB_SHA","")
    return (env.get("GITHUB_ACTIONS")=="true" and env.get("RUNNER_ENVIRONMENT")=="github-hosted"
            and env.get("GITHUB_REPOSITORY")==REPO and env.get("GITHUB_REF")==REF
            and env.get("GITHUB_EVENT_NAME")=="push" and env.get("GITHUB_RUN_ATTEMPT")=="1"
            and env.get("CRAFTAI_OWNER_PHYSICAL_GATE")=="one-native-owner-physical-close-r3"
            and bool(SHA.fullmatch(sha)) and sha!=EMPTY
            and event["repository"].get("full_name")==REPO and event.get("ref")==REF
            and event.get("before")==EMPTY and event.get("after")==sha
            and event.get("created") is True and event.get("deleted") is False
            and event.get("forced") is False)


def canonical(path):
    return path.is_absolute() and path.resolve()==path and not path.is_symlink()


def strict_object(pairs):
    row=dict(pairs)
    if len(row)!=len(pairs): raise ValueError("duplicate GitHub event field")
    return row


def regular_manifest(root, listing):
    rows=listing.split("\0")
    if not rows or rows[-1] != "": return False
    found=set()
    for row in rows[:-1]:
        head, delim, rel=row.partition("\t")
        if not delim or not re.fullmatch(r"100644 [a-f0-9]{40} 0",head):
            return False
        if rel not in NEW or rel in found: return False
        path=root/rel
        if not canonical(path) or not path.is_file(): return False
        found.add(rel)
    return found==NEW


def checkout_gate():
    root=Path.cwd()
    event=Path(os.environ["GITHUB_EVENT_PATH"])
    workspace=Path(os.environ["GITHUB_WORKSPACE"])
    temp=Path(os.environ["RUNNER_TEMP"])
    if (not all(canonical(p) for p in (root,event,workspace,temp)) or root!=workspace
            or not event.is_file() or not temp.is_dir() or temp==Path("/")
            or root==temp or root in temp.parents or temp in root.parents):
        return False
    with event.open("rb") as source:
        raw=source.read(1048577)
    if len(raw)>1048576 or not exact_event(os.environ,json.loads(raw,object_pairs_hook=strict_object)):
        return False

    def git(*args):
        return subprocess.run(["git",*args],text=True,stdout=subprocess.PIPE,
                              stderr=subprocess.DEVNULL,check=True,timeout=10).stdout.strip()
    parts=git("rev-list","--parents","-n","1","HEAD").split()
    return (parts==[os.environ["GITHUB_SHA"],PARENT]
            and git("rev-parse",PARENT+"^{tree}")==PARENT_TREE
            and set(git("diff","--name-only","--no-renames",PARENT,"HEAD").splitlines())==NEW
            and regular_manifest(root,git("ls-files","-s","-z","--",*sorted(NEW)))
            and not git("status","--porcelain","--untracked-files=all"))


def proc_identity(pid):
    if type(pid) is not int or pid<=1: raise ValueError("invalid monitored pid")
    proc=Path("/proc")/str(pid)
    fields=(proc/"stat").read_text().rsplit(")",1)[1].split()
    return int(fields[1]),int(fields[19])


def game_child(pid, leader, start, run, game, identity=proc_identity, cmdline=None):
    if pid==leader or not RUN.fullmatch(run) or not canonical(game): return False
    if cmdline is None:
        cmdline=lambda p:(Path("/proc")/str(p)/"cmdline").read_bytes().split(b"\0")
    try:
        args=cmdline(pid)
        if (os.fsencode("-Dcraftai.live.run="+run) not in args
                or os.fsencode("-Dcraftai.live.game="+str(game)) not in args
                or b"-Dcraftai.live.mode=enrichment_owner_physical" not in args):
            return False
        # Reject the HeadlessMC launcher itself: the actual mapped Minecraft process owns the X11 window.
        if b"--offline" in args or b"launch" in args:
            return False
        node=pid
        for _ in range(16):
            parent, born=identity(node)
            if node==leader:
                return born==start
            if parent<=1 or parent==node:
                break
            node=parent
    except (OSError,ValueError,IndexError):
        pass
    return False


def consume_launch(home, run, now=time.time):
    if not RUN.fullmatch(run) or not canonical(home) or not re.fullmatch(r"owner-physical-r3\.[A-Za-z0-9]{8}",home.name):
        return False
    try:
        folder=home.stat()
        if folder.st_uid!=os.getuid() or stat.S_IMODE(folder.st_mode)!=0o700:
            return False
        arm=home/"launch.private"
        fd=os.open(arm,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        with os.fdopen(fd,"rb") as f:
            s=os.fstat(f.fileno())
            if (not stat.S_ISREG(s.st_mode) or s.st_uid!=os.getuid()
                    or stat.S_IMODE(s.st_mode)!=0o600 or not 0<=now()-s.st_mtime<=60
                    or f.read(32)!=b"owner-r3 "+run.encode("ascii")+b"\n"):
                return False
        # An atomic claim is separate from the platform first-push condition. Same staged home cannot retry.
        (home/"launch.claimed").mkdir(mode=0o700)
    except (OSError,ValueError):
        return False
    return True


def fresh_game(game, parent):
    names={"worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar","craftai-locator-owner-physical-witness.jar",
           "Mekanism-1.21.1-10.7.19.85.jar","mineai-0.1.4-neoforge-1.21.1.jar"}
    if not canonical(game) or not canonical(parent) or game!=parent/"game" or not game.is_dir():
        return False
    if sorted(p.name for p in game.iterdir())!=["mods","options.txt"]:
        return False
    mods=game/"mods"
    return (canonical(mods) and mods.is_dir() and (game/"options.txt").is_file() and canonical(game/"options.txt")
            and {p.name for p in mods.iterdir()}==names
            and all(p.is_file() and canonical(p) for p in mods.iterdir()))


if __name__=="__main__":
    ok=False
    try: ok=sys.argv[1:]==["github-gate"] and checkout_gate()
    except (OSError,ValueError,KeyError,RecursionError,subprocess.SubprocessError): pass
    if not ok: raise SystemExit("FAIL owner_physical_one_shot_gate")
    print("PASS exact first-push owner_physical_one_shot_gate")
