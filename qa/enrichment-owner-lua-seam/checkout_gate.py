"""Unique read-only first-push admission for the one-world owner/Lua seam."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

BRANCH="qa/mekanism-enrichment-owner-lua-seam-live"
REF="refs/heads/"+BRANCH
REPO="rjs2333/CraftAI"
EMPTY="0"*40
PARENT="f1821895297c790a16e55dd0d5d330687f8f9a14"
PARENT_TREE="75be9227f1f74c6c1b795040087148c8264a9f69"
NEW={
    ".github/workflows/mekanism-enrichment-owner-lua-seam-live.yml",
    "qa/enrichment-locator/src/longlong/worksite/MekanismEnrichmentHostBridge.java",
    "qa/enrichment-owner-lua-seam/README.zh-CN.md",
    "qa/enrichment-owner-lua-seam/checkout_gate.py",
    "qa/enrichment-owner-lua-seam/drive_plan.py",
    "qa/enrichment-owner-lua-seam/materialize.py",
    "qa/enrichment-owner-lua-seam/overlay/longlong/worksite/OwnerLuaInspection.java",
    "qa/enrichment-owner-lua-seam/read_native.py",
    "qa/enrichment-owner-lua-seam/resources/META-INF/neoforge.mods.toml",
    "qa/enrichment-owner-lua-seam/run-ci.sh",
    "qa/enrichment-owner-lua-seam/run_review_display.py",
    "qa/enrichment-owner-lua-seam/src/craftai/ownerlua/OwnerLuaFixture.java",
    "qa/enrichment-owner-lua-seam/test/longlong/worksite/OwnerLuaEpochGateTest.java",
    "qa/enrichment-owner-lua-seam/test_checkout_gate.py",
    "qa/enrichment-owner-lua-seam/test_offline.py",
    "qa/enrichment-owner-lua-seam/verify_save.py",
    "qa/enrichment-owner-physical/drive_local_xvfb.py",
    "src/longlong/worksite/EnrichmentLocatorLua.java",
    "src/longlong/worksite/LocatorOwnerInput.java",
    "src/longlong/worksite/LocatorOwnerLocalInput.java",
}
SHA=re.compile(r"[a-f0-9]{40}",re.ASCII)


def exact_event(env, event):
    if type(event) is not dict or type(event.get("repository")) is not dict:
        return False
    sha=env.get("GITHUB_SHA","")
    return (env.get("GITHUB_ACTIONS")=="true" and env.get("RUNNER_ENVIRONMENT")=="github-hosted"
            and env.get("GITHUB_REPOSITORY")==REPO and env.get("GITHUB_REF")==REF
            and env.get("GITHUB_EVENT_NAME")=="push" and env.get("GITHUB_RUN_ATTEMPT")=="1"
            and env.get("CRAFTAI_OWNER_LUA_SEAM_GITHUB_GATE")=="one-native-owner-lua-seam-v1"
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

if __name__=="__main__":
    ok=False
    try: ok=sys.argv[1:]==["github-gate"] and checkout_gate()
    except Exception: pass
    if not ok: raise SystemExit("FAIL owner_lua_seam_first_push_gate")
    print("PASS owner_lua_seam_first_push_gate")
