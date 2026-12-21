"""Unique read-only first-push admission for the one-world owner/Lua seam."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

BRANCH="qa/mekanism-enrichment-single-isolated-r1"
REF="refs/heads/"+BRANCH
REPO="rjs2333/CraftAI"
EMPTY="0"*40
PARENT="749141ef0178bc4aec7a1e0ee25836e52d2ac7f1"
PARENT_TREE="2e77cc1419938232395ba76040047fd98a83afb1"
NEW={
    '.github/workflows/mekanism-enrichment-single-isolated-r1.yml',
    'qa/blind-live-isolation/PeerWire.java',
    'qa/blind-live-isolation/bridge.py',
    'qa/blind-live-isolation/host_assay.py',
    'qa/enrichment-single-isolated/README.zh-CN.md',
    'qa/enrichment-single-isolated/SingleNativeWire.java',
    'qa/enrichment-single-isolated/checkout_gate.py',
    'qa/enrichment-single-isolated/closeout.py',
    'qa/enrichment-single-isolated/derive_single.py',
    'qa/enrichment-single-isolated/driver.py',
    'qa/enrichment-single-isolated/host_attest.py',
    'qa/enrichment-single-isolated/inside.py',
    'qa/enrichment-single-isolated/namespace.sh',
    'qa/enrichment-single-isolated/outer.py',
    'qa/enrichment-single-isolated/safe_tree.py',
    'qa/enrichment-single-isolated/stage.py',
    'qa/enrichment-single-isolated/supervisor.py',
    'qa/enrichment-single-isolated/test_boundary.py',
    'qa/enrichment-single-isolated/test_single.py',
}
SHA=re.compile(r"[a-f0-9]{40}",re.ASCII)


def exact_event(env, event):
    if type(event) is not dict or type(event.get("repository")) is not dict:
        return False
    sha=env.get("GITHUB_SHA","")
    return (env.get("GITHUB_ACTIONS")=="true" and env.get("RUNNER_ENVIRONMENT")=="github-hosted"
            and env.get("GITHUB_REPOSITORY")==REPO and env.get("GITHUB_REF")==REF
            and env.get("GITHUB_EVENT_NAME")=="push" and env.get("GITHUB_RUN_ATTEMPT")=="1"
            and env.get("CRAFTAI_SINGLE_ISOLATED_GITHUB_GATE")=="one-native-single-isolated-r1"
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
            and git("diff","--name-only","-z","--no-renames",PARENT,"HEAD").split("\0")[-1]==""
            and set(git("diff","--name-only","-z","--no-renames",PARENT,"HEAD").split("\0")[:-1])==NEW
            and regular_manifest(root,git("ls-files","-s","-z","--",*sorted(NEW)))
            and not git("status","--porcelain","--untracked-files=all"))

if __name__=="__main__":
    ok=False
    try: ok=sys.argv[1:]==["github-gate"] and checkout_gate()
    except Exception: pass
    if not ok: raise SystemExit("FAIL single_isolated_first_push_gate")
    print("PASS single_isolated_first_push_gate")
