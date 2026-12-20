#!/usr/bin/env python3
"""Project only enumerated fixture stage marks; no raw launcher text leaves disk."""
import argparse
import os
from pathlib import Path
import re
import stat


STAGES={"fixture_entry","entry_rejected","entry_accepted","first_client_tick","title_reached",
        "world_requested","first_integrated_tick","owner_visible","recipe_lookup_started","native_product_ready",
        "companion_ready","initial_mi_guidebook_seen","companion_client_bound", "mixed_armed","mixed_client_task_seen","mixed_lua_dispatched",
        "mixed_lua_settled","mixed_verified","empty_armed","empty_client_task_seen","empty_lua_dispatched","empty_lua_settled",
        "empty_verified","denied_armed","denied_client_task_seen","denied_lua_dispatched","denied_lua_settled","denied_verified",
        "save_started","save_recorded",
        "shutdown_requested","fixture_rejected"}
PREFIX=re.compile(rb"(?:^|[\s:])CRAFTAI_ALLOY_BRIDGE_V1 ([a-z_]{1,40})(?:\x1b\[[0-9;]{0,24}m)*\s*$")
LIMIT=4*1024*1024


def observed(log):
    if not log.is_file() or log.is_symlink():
        return []
    with os.fdopen(os.open(log,os.O_NOFOLLOW|os.O_RDONLY|os.O_NONBLOCK),"rb") as f:
        if not stat.S_ISREG(os.fstat(f.fileno()).st_mode):
            return []
        raw=f.read(LIMIT)
    phases=[]
    for line in raw.splitlines():
        if len(line)>4096:
            continue
        marker=PREFIX.search(line)
        if marker is not None:
            name=marker.group(1).decode("ascii")
            if name in STAGES and name not in phases:
                phases.append(name)
    return phases


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log",type=Path)
    parser.add_argument("--outcome",required=True,choices=("closed","timeout","launcher_failed"))
    a=parser.parse_args()
    try:
        marks=observed(a.log)
    except OSError:
        marks=[]
    print(f"awakened-alloy phases={','.join(marks) if marks else 'unobserved'} outcome={a.outcome}")


if __name__=="__main__":
    main()
