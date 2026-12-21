#!/usr/bin/env python3
"""Strict first-creation event and read-only checkout proof. Failure reveals no event data."""
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys

REF = "refs/heads/qa/workshop-268-combined-one-world"
REPO = "rjs2333/CraftAI"
REPO_ID = 1504035015
LIMIT = 512 * 1024
ZERO = "0" * 40
SHARED = ".shared-workshop-qa"
SHARED_COMMIT = "2c61f63c0780485088d82d171978eda1c210a643"
SHARED_TREE = "cb801d9063727dab482f623a7e197bc6eaf438ee"
QA = "qa/workshop-268-live/"
HEAT = "qa/mek-heat-coverage/"
EXEC = {"launch-adapter.sh", "run-ci.sh", "run-private.sh", "test-entry-cutoff.sh"}
WORKSHOP = (
    "README.zh-CN.md", "event_gate.py", "fetch-runtime.py", "launch-adapter.sh", "materialize.py", "official-mods.tsv",
    "run-ci.sh", "run-private.sh", "shared-source.sha256", "src/craftai/wave/WorkshopParking.java",
    "src/craftai/wave/ae2/Ae2Diagnostics.java", "src/craftai/wave/ae2/Ae2EdgeCases.java",
    "src/craftai/wave/layout/LayoutCases.java", "src/craftai/wave/legacy/LegacyMekRecipeCase.java",
    "src/craftai/wave/meksides/MekSidesCases.java", "summarize-diag.py", "test-closeout.py",
    "test-entry-cutoff.sh", "verify-shared.py",
)
HEAT_FILES = ("README.zh-CN.md", "compile-only.py", "heat-closeout.py", "test-closeout.py",
       "src/craftai/wave/mekheat/MekHeatCases.java", "src/craftai/wave/mekheat/MekHeatWire.java",
       "test/craftai/wave/mekheat/WitnessWireControls.java")
ROSTER = {
    **{QA+path: ("000000","100755" if path in EXEC else "100644","A") for path in WORKSHOP},
    **{HEAT+path: ("000000","100644","A") for path in HEAT_FILES},
    ".github/workflows/workshop-268-combined-one-world.yml": ("000000","100644","A"),
    "qa/layout-preview-live/layout_native.py":("000000","100644","A"),
}

def hex_sha(head):
    return type(head) is str and re.fullmatch(r"[0-9a-f]{40}", head) is not None and head != ZERO

def admitted(env, event, head):
    if type(event) is not dict or not hex_sha(head):
        return False
    repo=event.get("repository")
    return (
        type(repo) is dict and repo.get("full_name")==REPO and type(repo.get("id")) is int and repo["id"]==REPO_ID
        and env.get("GITHUB_ACTIONS")=="true" and env.get("RUNNER_ENVIRONMENT")=="github-hosted"
        and env.get("GITHUB_REPOSITORY")==REPO and env.get("GITHUB_REPOSITORY_ID")==str(REPO_ID)
        and env.get("GITHUB_EVENT_NAME")=="push" and env.get("GITHUB_RUN_ATTEMPT")=="1"
        and env.get("GITHUB_REF")==REF and env.get("GITHUB_SHA")==head
        and event.get("ref")==REF and event.get("created") is True and event.get("deleted") is False
        and event.get("forced") is False and event.get("before")==ZERO and event.get("after")==head
    )

def unique(pairs):
    d={}
    for key,value in pairs:
        if key in d: raise ValueError("duplicate_event_key")
        d[key]=value
    return d

def event_file(file,head):
    if not file.is_file() or file.is_symlink() or file.stat().st_size>LIMIT:
        return False
    with file.open("rb") as inp:
        raw=inp.read(LIMIT+1)
    return len(raw)<=LIMIT and admitted(os.environ,json.loads(raw,object_pairs_hook=unique),head)

def git(root,*args):
    return subprocess.check_output(["git","-c","core.filemode=true","-c","core.fsmonitor=false",
                                    "-C",str(root),*args],stderr=subprocess.DEVNULL,timeout=40)

def fields(out):
    if not out:return []
    if not out.endswith(b"\x00"):raise ValueError("unsafe_git_shape")
    return out[:-1].split(b"\x00")

def diff_roster(raw):
    parts=fields(raw)
    if len(parts)%2:return None
    found={}
    for cols,path in zip(parts[::2],parts[1::2],strict=True):
        meta=cols.decode("ascii").split(" ")
        if (len(meta)!=5 or not meta[0].startswith(":") or not path or
                any(re.fullmatch(r"[0-9a-f]{40}",m) is None for m in meta[2:4])):
            return None
        name=path.decode("ascii")
        if name in found:return None
        found[name]=(meta[0][1:],meta[1],meta[4])
    return found

def regular_inventory(root):
    seen=set()
    for row in fields(git(root,"ls-tree","-r","-z","HEAD")):
        meta,name=row.split(b"\t",1)
        mode,kind,oid=meta.split()
        candidate=root
        if name in seen or kind!=b"blob" or mode not in (b"100644",b"100755"):
            return False
        seen.add(name)
        segments=name.decode("ascii").split("/")
        if any(s in {"", ".", "..", ".git"} for s in segments):return False
        for i,part in enumerate(segments):
            candidate=candidate/part
            node=candidate.lstat()
            if i<len(segments)-1:
                if not stat.S_ISDIR(node.st_mode):return False
            elif not stat.S_ISREG(node.st_mode) or bool(node.st_mode & stat.S_IXUSR)!=(mode==b"100755"):
                return False
    return bool(seen)

def plain_directory(root):
    return root.is_absolute() and root==root.resolve(strict=True) and stat.S_ISDIR(root.lstat().st_mode)

def tracked_clean(root):
    return not git(root,"diff","--name-only","--no-ext-diff","-z") and \
           not git(root,"diff","--cached","--name-only","--no-ext-diff","-z") and regular_inventory(root)

def leftovers(root):
    # Intentionally do not pass --exclude-standard: ignored payloads also count as untracked.
    return set(fields(git(root,"ls-files","--others","-z")))

def pinned_shared(root):
    child=root/SHARED
    if not plain_directory(child):
        return False
    return (git(child,"rev-parse","--show-toplevel").decode().rstrip("\n")==str(child)
            and git(child,"rev-parse","HEAD").decode().strip()==SHARED_COMMIT
            and git(child,"rev-parse","HEAD^{tree}").decode().strip()==SHARED_TREE
            and tracked_clean(child) and not leftovers(child))

def checkout(root,head,stage):
    if not plain_directory(root) or not hex_sha(head) or stage not in {"early","shared"}:
        return False
    if git(root,"rev-parse","HEAD").decode().strip()!=head or not tracked_clean(root):
        return False
    diff=git(root,"diff","--raw","--no-abbrev","--no-renames","-z","HEAD^","HEAD")
    if diff_roster(diff)!=ROSTER:
        return False
    other=leftovers(root)
    if stage=="early":
        return not other and not os.path.lexists(root/SHARED)
    marker=(SHARED+"/").encode("ascii")
    return bool(other) and all(entry.startswith(marker) for entry in other) and pinned_shared(root)

def clean_runner_home(temp, home, identity):
    """Only the original directly nested mktemp directory, never ancestor/link/replacement."""
    if (not plain_directory(temp) or home.parent!=temp or
          re.fullmatch(r"craftai-workshop-268\.[a-zA-Z0-9]{8}",home.name) is None
          or re.fullmatch(r"[0-9]+:[0-9]+",identity) is None or not shutil.rmtree.avoids_symlink_attacks):
        return False
    d=os.open(temp,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW)
    try:
        st=os.stat(home.name,dir_fd=d,follow_symlinks=False)
        if not stat.S_ISDIR(st.st_mode) or st.st_uid!=os.geteuid() or f"{st.st_dev}:{st.st_ino}"!=identity:
            return False
        shutil.rmtree(home.name,dir_fd=d)
        return True
    finally:
        os.close(d)

def self_test_cleanup():
    import tempfile
    with tempfile.TemporaryDirectory() as tmp:
        temp=Path(tmp).resolve()
        outside=temp/"kept";outside.mkdir()
        (outside/"keep").write_text("test data")
        home=temp/"craftai-workshop-268.12345678";home.mkdir()
        (home/"link-to-outside").symlink_to(outside,target_is_directory=True)
        old=home.lstat();identity=f"{old.st_dev}:{old.st_ino}"
        assert not clean_runner_home(temp,home,"0:1")
        assert not clean_runner_home(temp,temp,"0:1")
        assert not clean_runner_home(temp,outside,identity)
        backup=temp/"previous";home.rename(backup)
        home.symlink_to(outside,target_is_directory=True)
        assert not clean_runner_home(temp,home,identity)
        home.unlink();home.mkdir()
        assert not clean_runner_home(temp,home,identity)
        home.rmdir();backup.rename(home)
        assert clean_runner_home(temp,home,identity)
        assert not home.exists() and (outside/"keep").is_file()
    print("PASS real isolated cleanup: owned directory only; parent, sibling, symlink and replaced inode preserved")

def self_test_checkout():
    """Actual local git trees: regular/mode/status and boundary checks, no game/network."""
    import tempfile
    global SHARED_COMMIT,SHARED_TREE
    saved=SHARED_COMMIT,SHARED_TREE
    with tempfile.TemporaryDirectory() as temp:
        trial=Path(temp).resolve()
        root=trial/"root";root.mkdir()
        def commit(folder,label):
            git(folder,"add","-A")
            git(folder,"-c","user.name=QA","-c","user.email=qa@invalid.example","commit","-qm",label)
            return git(folder,"rev-parse","HEAD").decode().strip()
        def lay(path,mode,text):
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_text(text)
            path.chmod(0o755 if mode=="100755" else 0o644)
        git(root,"init","-q")
        lay(root/".gitignore","100644","build/\n")
        for path,(before,after,status) in ROSTER.items():
            if status=="M":lay(root/path,before,"before\n")
        base=commit(root,"fixture-before")
        for path,(_,after,_) in ROSTER.items():
            lay(root/path,after,"after\n")
        good=commit(root,"fixture-after")
        assert checkout(root,good,"early")
        assert not checkout(root,good,"shared")
        build=root/"build";build.mkdir()
        lay(build/"ignored.jar","100644","synthetic ignored file")
        assert not checkout(root,good,"early")
        (build/"ignored.jar").unlink();build.rmdir()
        bad=root/next(p for p,value in ROSTER.items() if value[2]=="A" and value[1]=="100644")
        bad.chmod(0o755)
        assert not checkout(root,good,"early")
        # Commit the real mode substitutions on siblings of the correct fixture.
        git(root,"reset","--mixed",base)
        wrong_mode=commit(root,"fixture-unexpected-exec")
        assert not checkout(root,wrong_mode,"early")
        git(root,"checkout","-q","--detach",good)
        bad.unlink();bad.symlink_to("never-follow-this")
        assert not checkout(root,good,"early")
        git(root,"reset","--mixed",base)
        wrong_link=commit(root,"fixture-unexpected-link")
        assert not checkout(root,wrong_link,"early")
        git(root,"checkout","-q","--detach",good)
        assert checkout(root,good,"early")
        child=root/SHARED;child.mkdir();git(child,"init","-q")
        lay(child/"real.txt","100644","pinned content")
        try:
            SHARED_COMMIT=commit(child,"fixture-nested-good")
            SHARED_TREE=git(child,"rev-parse","HEAD^{tree}").decode().strip()
            assert not checkout(root,good,"early")
            assert checkout(root,good,"shared")
            lay(child/"untracked.txt","100644","no")
            assert not checkout(root,good,"shared")
            (child/"untracked.txt").unlink()
            lay(root/"stray.txt","100644","no")
            assert not checkout(root,good,"shared")
            (root/"stray.txt").unlink()
            assert checkout(root,good,"shared")
            lay(child/"real.txt","100644","unapproved checked-out drift")
            assert not checkout(root,good,"shared")
        finally:
            SHARED_COMMIT,SHARED_TREE=saved
    print("PASS local Git boundary: exact A/M and mode, committed link, executable drift, ignored files, pinned nested source and late contamination")

def main(args):
    try:
        if args==["--self-test-cleanup"]:
            self_test_cleanup()
            return 0
        if len(args)==4 and args[0]=="--clean-runner-home":
            return 0 if clean_runner_home(Path(args[1]),Path(args[2]),args[3]) else 1
        if args==["--self-test-checkout"]:
            self_test_checkout()
            return 0
        if len(args)==4 and args[0]=="--checkout":
            return 0 if checkout(Path(args[1]),args[2],args[3]) else 1
        if len(args)!=2: return 1
        return 0 if event_file(Path(args[0]),args[1]) else 1
    except (OSError,TypeError,ValueError,RecursionError,subprocess.SubprocessError):
        return 1

if __name__=="__main__":
    raise SystemExit(main(sys.argv[1:]))
