#!/usr/bin/env python3
"""Gate the sole initial push plus exact source roster, independently of Actions YAML."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT=Path(__file__).resolve().parents[2]
QA="qa/mek-configurator-live/"
REF="refs/heads/qa/mekanism-configurator-companion-live"
FILES={".github/workflows/mekanism-configurator-companion-live.yml"} | {
    QA+n for n in ("ConfiguratorGateTest.java","ConfiguratorLuaFenceTest.java","README.zh-CN.md","materialize-configurator.py",
                   "test-closeout.py","test-shell-rejection.py","geometry_saved.py","fixed-diagnostics.py","guard.py","run-ci.sh",
                   "src/craftai/wave/mekconfig/ConfiguratorCase.java")
}

def require(ok):
    if not ok: raise ValueError("workflow gate closed")

def git(*args):
    return subprocess.run(["git","-C",str(ROOT),*args],check=True,capture_output=True).stdout.decode("ascii").rstrip("\n")

def main():
    for k,v in {"GITHUB_ACTIONS":"true","GITHUB_REPOSITORY":"rjs2333/CraftAI","GITHUB_EVENT_NAME":"push",
                "GITHUB_RUN_ATTEMPT":"1","GITHUB_REF":REF,"CRAFTAI_WAVE_ONE_SHOT":"explicit-mek-configurator-once-v1"}.items():
        require(os.environ.get(k)==v)
    event_path=Path(os.environ["GITHUB_EVENT_PATH"])
    require(event_path.is_file() and event_path.stat().st_size<512*1024)
    event=json.loads(event_path.read_bytes())
    head=os.environ["GITHUB_SHA"]
    require(re.fullmatch("[0-9a-f]{40}",head) and head==git("rev-parse","HEAD"))
    require(event.get("created") is True and event.get("deleted") is False and event.get("ref")==REF
            and event.get("before")=="0"*40 and event.get("after")==head)
    parent="362f4c7198bc3f638c237b8aa08682b4e355a6b4"
    product="407a20dadd66c24d107adcce0f9cbc28f6c4b907"
    require(git("show","-s","--format=%P",head)==parent)
    require(git("rev-parse",parent+"^{tree}")=="96efc0c959bbd3d47ca9f67062dac5085079493e")
    require(git("show","-s","--format=%P",parent)==product)
    require(git("rev-parse",product+"^{tree}")=="d08fffd775c5c8776476eb8115483592d007df17")
    changes=git("diff","--no-renames","--name-status","-z",parent,head).removesuffix("\0").split("\0")
    require(set(zip(changes[::2],changes[1::2],strict=True))=={("A",p) for p in FILES})
    require(len(changes)==2*len(FILES))
    for path in FILES:
        row=git("ls-tree",head,"--",path)
        require(row.startswith(("100644 blob ","100755 blob ")))
        require(int(git("cat-file","-s",head+":"+path))<128*1024)
        require(ROOT.joinpath(path).is_file() and not ROOT.joinpath(path).is_symlink())
    require(not git("diff","--name-only",head,"--"))
    print("PASS exact_mek_configurator_first_push_source_gate")

if __name__=="__main__":
    try: main()
    except Exception:
        print("FAIL mek_configurator_workflow_gate",file=sys.stderr)
        raise SystemExit(1) from None
