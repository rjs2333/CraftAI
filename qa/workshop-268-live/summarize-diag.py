#!/usr/bin/env python3
"""Publish fixed fixture markers only. Never copy raw client logs or exception messages."""
from pathlib import Path
import re
import sys

CASES = frozenset("""
startup world bind save layout_powah layout_ars ae2_linked mek_sides_enrich mek_sides_denied mek_heat_quantum_unbound mek_heat_heater_unsupported mek_heat_scope_denied mek_stock_crystallizing
ars_source_empty ars_source_partial ars_source_obscured ars_source_creative ars_source_revoked
skillforge_orb_identified skillforge_powah_recipe skillforge_furnace_unsupported skillforge_revoked
""".split())
LIVE = frozenset({"server","client"})
STEPS = frozenset("STARTUP WORLD BIND SELECT POLICY STABILIZE ARM DISPATCH VERIFY SAVE".split())
CODES = frozenset("""
ASSERTION UNEXPECTED LINKAGE PROGRAM_CUT CASE_TIMEOUT PARKING_UNAVAILABLE PARKING_LANDING COLOR_PRECONDITION COLOR_NATIVE_REFUSED COLOR_NOT_APPLIED NONLOCAL_PART
NODE_PENDING BOOT_PENDING ANCHOR_POWER_PENDING CONTROLLER_PENDING LINK_STILL_PRESENT GRID_NOT_SPLIT LINK_NOT_PRESENT LINK_ASYMMETRIC
NETWORK_NOT_JOINED NEIGHBOR_POWER_PENDING DRIVE_PENDING DRIVE_STILL_ACTIVE CHANNEL_PENDING UNCHANGED_TICKS_PENDING SETTLE_DRIFT
LUA_NO_RECEIPT LUA_FACING_UNOBSERVED LUA_ANCHOR_UNOBSERVED LUA_NATIVE_UNOBSERVED LUA_STATUS_MISMATCH LUA_EDGE_MISMATCH
LUA_CHANNEL_MISMATCH LUA_REASON_MISMATCH LUA_TICK BLOCK_DRIFT NATIVE_DRIFT POLICY_DRIFT HEAT_SCOPE_MISMATCH HEAT_SCOPE_UNREADABLE
HEAT_NATIVE_IDENTITY HEAT_NATIVE_MATRIX HEAT_NATIVE_CAPABILITY ARS_PREFILL_NO_EMPTY_HOTBAR ARS_PREFILL_HAND_OR_SELECTION
""".split())
HEAT_CASES=frozenset({"mek_heat_quantum_unbound","mek_heat_heater_unsupported","mek_heat_scope_denied"})
LIMIT=1024*1024


def summary(raw):
    proofs=[]
    native=[]
    old=None
    detail=None
    for line in raw.splitlines():
        if len(line)>128 or not line.isascii():
            continue
        parts=line.decode("ascii").split(" ")
        if (len(parts)==2 and parts[0]=="CRAFTAI_WORKSHOP_PROOF" and parts[1] in CASES
                and parts[1] not in {"startup","world","bind","save"} and parts[1] not in proofs):
            proofs.append(parts[1])
        elif (len(parts)==3 and parts[0]=="CRAFTAI_WORKSHOP_NATIVE" and parts[1] in HEAT_CASES
              and parts[2]=="HEAT_NATIVE_STABLE" and line not in native):
            native.append(line)
        elif (len(parts)==3 and parts[0]=="CRAFTAI_WAVE_FAILED" and parts[1] in LIVE and parts[2] in CASES):
            old=old or line
        elif (len(parts)==5 and parts[0]=="CRAFTAI_WORKSHOP_DIAG" and parts[1] in LIVE and parts[2] in CASES
                and parts[3] in STEPS and parts[4] in CODES):
            detail=detail or line
    out=[b"CRAFTAI_WORKSHOP_PROOF "+c.encode("ascii") for c in proofs]
    out.extend(native)
    out.extend(v for v in (old,detail) if v is not None)
    return out


def self_test():
    sample=b"""[private] do not reveal /home/example
CRAFTAI_WORKSHOP_PROOF ae2_linked
CRAFTAI_WORKSHOP_PROOF ae2_linked
CRAFTAI_WORKSHOP_PROOF arbitrary
CRAFTAI_WORKSHOP_PROOF save
CRAFTAI_WORKSHOP_DIAG server layout_ars VERIFY arbitrary_secret
CRAFTAI_WORKSHOP_DIAG server layout_ars VERIFY NATIVE_DRIFT /home/example
CRAFTAI_WAVE_FAILED server layout_ars
CRAFTAI_WAVE_FAILED server mek_sides_enrich
CRAFTAI_WORKSHOP_DIAG server layout_ars VERIFY NATIVE_DRIFT
CRAFTAI_WORKSHOP_DIAG server mek_sides_enrich VERIFY BLOCK_DRIFT
"""
    assert summary(sample)==[b"CRAFTAI_WORKSHOP_PROOF ae2_linked",b"CRAFTAI_WAVE_FAILED server layout_ars",
                             b"CRAFTAI_WORKSHOP_DIAG server layout_ars VERIFY NATIVE_DRIFT"]
    assert summary(b"CRAFTAI_WORKSHOP_DIAG server layout_ars VERIFY NATIVE_DRIFT\x1b\n")==[]
    assert summary(b"CRAFTAI_WORKSHOP_NATIVE mek_heat_quantum_unbound HEAT_NATIVE_STABLE\n"
                   b"CRAFTAI_WORKSHOP_NATIVE mek_heat_quantum_unbound HEAT_NATIVE_STABLE\n"
                   b"CRAFTAI_WORKSHOP_NATIVE arbitrary HEAT_NATIVE_STABLE\n"
                   b"CRAFTAI_WORKSHOP_NATIVE mek_heat_quantum_unbound HEAT_NATIVE_STABLE /private\n"
                   b"CRAFTAI_WORKSHOP_DIAG server mek_heat_quantum_unbound ARM HEAT_SCOPE_MISMATCH\n")==[
                       b"CRAFTAI_WORKSHOP_NATIVE mek_heat_quantum_unbound HEAT_NATIVE_STABLE",
                       b"CRAFTAI_WORKSHOP_DIAG server mek_heat_quantum_unbound ARM HEAT_SCOPE_MISMATCH"]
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
