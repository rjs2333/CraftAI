#!/usr/bin/env python3
"""Escalate fixed marks only from the capped private client log."""
import re
import sys
from pathlib import Path

STEP=re.compile(rb"(?:^| )CRAFTAI_MEK_CFG_STEP (native_companion_one_face|revoked_click_no_change)\s*$")
FAILURE=re.compile(rb"(?:^| )CRAFTAI_WAVE_FAILED (client|server|unexpected_program_cut) (startup|world|bind|save|cfg_native_item_north|cfg_revoked)\s*$")

def summarize(path):
    seen=[];fail=set()
    if path.is_file() and not path.is_symlink():
        with path.open("rb") as stream:
            cap=2*1024*1024
            stream.seek(max(0,path.stat().st_size-cap))
            raw=stream.read(cap)
        for line in raw.splitlines():
            if len(line)>1024: continue
            mark=STEP.search(line)
            if mark and mark[1] not in seen: seen.append(mark[1])
            bad=FAILURE.search(line)
            if bad: fail.add(b":".join(bad.groups()))
    print("DIAG configurator_native_steps="+(b",".join(seen).decode("ascii") or "none"))
    if fail: print("DIAG configurator_failure="+b",".join(sorted(fail)).decode("ascii"))

try:
    summarize(Path(sys.argv[1])/"shared-client-console.private.log")
except Exception:
    print("DIAG configurator_native_steps=unavailable")
