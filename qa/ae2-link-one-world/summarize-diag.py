#!/usr/bin/env python3
"""Publish fixed fixture markers only. Never copy raw client logs or exception messages."""
from pathlib import Path
import re
import sys

CASES = frozenset("""
startup world bind save ae2_linked ae2_color_cut ae2_ad_hoc ae2_protected ae2_unapproved ae2_denied
""".split())
LIVE = frozenset({"server","client"})
STEPS = frozenset("STARTUP WORLD BIND SELECT POLICY STABILIZE ARM DISPATCH VERIFY SAVE".split())
CODES = frozenset("""
ASSERTION UNEXPECTED LINKAGE PROGRAM_CUT CASE_TIMEOUT COLOR_PRECONDITION COLOR_NATIVE_REFUSED COLOR_NOT_APPLIED NONLOCAL_PART
NODE_PENDING BOOT_PENDING ANCHOR_POWER_PENDING CONTROLLER_PENDING LINK_STILL_PRESENT GRID_NOT_SPLIT LINK_NOT_PRESENT LINK_ASYMMETRIC
NETWORK_NOT_JOINED NEIGHBOR_POWER_PENDING DRIVE_PENDING DRIVE_STILL_ACTIVE CHANNEL_PENDING UNCHANGED_TICKS_PENDING SETTLE_DRIFT
LUA_NO_RECEIPT LUA_FACING_UNOBSERVED LUA_ANCHOR_UNOBSERVED LUA_NATIVE_UNOBSERVED LUA_STATUS_MISMATCH LUA_EDGE_MISMATCH
LUA_CHANNEL_MISMATCH LUA_REASON_MISMATCH LUA_TICK BLOCK_DRIFT NATIVE_DRIFT POLICY_DRIFT
""".split())
LIMIT=1024*1024


def summary(raw):
    proofs=[]
    old=None
    detail=None
    for line in raw.splitlines():
        if len(line)>128 or not line.isascii():
            continue
        parts=line.decode("ascii").split(" ")
        if (len(parts)==2 and parts[0]=="CRAFTAI_AE2_PROOF" and parts[1] in CASES
                and parts[1].startswith("ae2_") and parts[1] not in proofs):
            proofs.append(parts[1])
        elif (len(parts)==3 and parts[0]=="CRAFTAI_WAVE_FAILED" and parts[1] in LIVE and parts[2] in CASES):
            old=old or line
        elif (len(parts)==5 and parts[0]=="CRAFTAI_AE2_DIAG" and parts[1] in LIVE and parts[2] in CASES
                and parts[3] in STEPS and parts[4] in CODES):
            detail=detail or line
    out=[b"CRAFTAI_AE2_PROOF "+c.encode("ascii") for c in proofs]
    out.extend(v for v in (old,detail) if v is not None)
    return out


def self_test():
    sample=b"""[private] do not reveal /home/example
CRAFTAI_AE2_PROOF ae2_linked
CRAFTAI_AE2_PROOF ae2_linked
CRAFTAI_AE2_PROOF arbitrary
CRAFTAI_AE2_PROOF save
CRAFTAI_AE2_DIAG server ae2_color_cut VERIFY arbitrary_secret
CRAFTAI_AE2_DIAG server ae2_color_cut VERIFY NATIVE_DRIFT /home/example
CRAFTAI_WAVE_FAILED server ae2_color_cut
CRAFTAI_WAVE_FAILED server ae2_ad_hoc
CRAFTAI_AE2_DIAG server ae2_color_cut VERIFY NATIVE_DRIFT
CRAFTAI_AE2_DIAG server ae2_ad_hoc VERIFY BLOCK_DRIFT
"""
    assert summary(sample)==[b"CRAFTAI_AE2_PROOF ae2_linked",b"CRAFTAI_WAVE_FAILED server ae2_color_cut",
                             b"CRAFTAI_AE2_DIAG server ae2_color_cut VERIFY NATIVE_DRIFT"]
    assert summary(b"CRAFTAI_AE2_DIAG server ae2_color_cut VERIFY NATIVE_DRIFT\x1b\n")==[]
    src=Path(__file__).parent/"src/craftai/wave/ae2/Ae2Diagnostics.java"
    text=src.read_text()
    for enum,expected in [("Step",STEPS),("Code",CODES)]:
        match=re.search(r"enum "+enum+r"\s*\{([^{}]+)\}",text)
        assert match and set(re.findall(r"[A-Z][A-Z_]+",match[1]))==expected
    print("PASS AE2 public diagnostics cap, whitelist and fixed Java vocabulary")


def main(args):
    if args==["--self-test"]:
        self_test()
    elif len(args)==1:
        path=Path(args[0])
        try:
            if not path.is_file() or path.is_symlink():
                return
            with path.open("rb") as f:
                f.seek(0,2)
                size=f.tell()
                f.seek(max(0,size-LIMIT))
                data=f.read(LIMIT)
            if size>LIMIT:
                data=data.partition(b"\n")[2]    # start at the first complete line
            for line in summary(data):
                print(line.decode("ascii"))
        except OSError:
            return


if __name__=="__main__":
    main(sys.argv[1:])
