#!/usr/bin/env python3
"""Fail closed before the existing launch adapter sees any profile."""
import hashlib
import os
from pathlib import Path
import re
import sys

HERE = Path(__file__).resolve().parent
MINEAI = "192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969"

def require(value):
    if not value: raise SystemExit("FAIL shared_staged_mods_not_exact")

def main(mods):
    need = set(line.split("\t",1)[1] for line in (HERE/"mod-inputs.tsv").read_text().splitlines())
    need.add(MINEAI)
    pins = {name: os.getenv(env,"") for name,env in (
        ("craftai-wave-shared-witness.jar","CRAFTAI_SHARED_WITNESS_SHA"),
        ("worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar","CRAFTAI_SHARED_PRODUCT_SHA"),
    )}
    require(all(re.fullmatch(r"[0-9a-f]{64}",v) and v not in need for v in pins.values()))
    need.update(pins.values())
    require(len(need)==9 and mods.is_dir() and not mods.is_symlink())
    staged=list(mods.iterdir())
    require(len(staged)==9 and all(p.is_file() and not p.is_symlink() and p.suffix==".jar" for p in staged))
    for f in staged:
        with f.open("rb") as src:
            sha=hashlib.file_digest(src,"sha256").hexdigest()
        require(sha in need and (f.name not in pins or sha==pins[f.name]))
        need.remove(sha)
    require(not need and all((mods/n).is_file() for n in pins))
    print("PASS shared_stage_exact_nine_mods")

if __name__=="__main__":
    require(len(sys.argv)==2)
    main(Path(sys.argv[1]))
