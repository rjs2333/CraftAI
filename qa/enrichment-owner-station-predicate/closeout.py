"""Closed one-world native save and fixed receipts only; never emit identities or old logs."""
from collections import Counter
import json
from pathlib import Path
import re
import struct
import sys
import uuid

import os
import stat
sys.path.insert(0,str(Path(__file__).resolve().parent.parent/"enrichment-owner-lua-seam"))
try:
    from read_native import need, nbt, not_locked
finally:
    sys.path.pop(0)
from verify_trace import verify as station_trace

CASES={"cancelled":(False,0,False,0)}
END=("close_started","native_stopping","native_stopped","close_returned")


def strict(pairs):
    d=dict(pairs)
    need(len(d)==len(pairs),"duplicate")
    return d


def closeout(game,run,accepted,observe=lambda _phase:None):
    need(game.is_absolute() and game.resolve()==game and re.fullmatch(r"[a-f0-9]{16}",run),"preflight")
    name="locator-owner-lua-"+run
    need(type(accepted) is int and accepted in {4,5},"driver_count")
    request=game/"owner-lua-control"/"key.request"
    need(request.resolve()==request,"request_path")
    fd=os.open(request,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as final_input:
        meta=os.fstat(final_input.fileno())
        need(stat.S_ISREG(meta.st_mode) and meta.st_uid==os.getuid()
             and stat.S_IMODE(meta.st_mode)==0o600,"final_input")
        need(final_input.read(65)==f"{accepted} accept\n".encode("ascii"),"final_request")
    file=game/"owner-lua-control"/"private.jsonl"
    need(file.resolve()==file,"receipt")
    fd=os.open(file,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as private:
        meta=os.fstat(private.fileno())
        need(stat.S_ISREG(meta.st_mode) and meta.st_uid==os.getuid()
             and stat.S_IMODE(meta.st_mode)==0o600,"receipt")
        raw=private.read(8193)
    need(raw.endswith(b"\n") and 0<len(raw)<=8192,"incomplete_receipt")
    rows=[json.loads(line,object_pairs_hook=strict) for line in raw.decode("ascii").splitlines()]
    need(all(set(r)=={"event","data"} for r in rows)
         and [r["event"] for r in rows]==["launch","staged",*CASES,"approval","saved",*END],"order")
    observe("receipt_order")
    by={r["event"]:r["data"] for r in rows}
    need(by["launch"]=={"world":name,"models":0} and type(by["launch"]["models"]) is int,"thin")
    keys=by["staged"]
    owner,body=uuid.UUID(keys["owner"]),uuid.UUID(keys["body"])
    need(owner!=body and keys=={"owner":str(owner),"body":str(body)},"body")
    ticks=[]
    for ident,(current,native,bound,withdrawals) in CASES.items():
        row=by[ident]
        need(row=={"tick":row["tick"],"current":current,"native":native,"bound":bound,"withdrawals":withdrawals}
             and all(type(row[x]) is int for x in ("tick","native","withdrawals"))
             and all(type(row[x]) is bool for x in ("current","bound")),"callback")
        ticks.append(row["tick"])
    approval=by["approval"]
    need(set(approval)=={"tick","terminal","first","captured_expected"}
         and type(approval["tick"]) is int and all(type(approval[k]) is str for k in
         ("terminal","first","captured_expected")),"native_approval")
    proof=station_trace(game,closed=True,accepted=accepted)
    need(proof is not None and proof=="STATION_PREDICATE "+" ".join(
        f"{key}={approval[key]}" for key in ("terminal","first","captured_expected")), "approval_binding")
    ticks.append(approval["tick"])
    saved=by["saved"]
    need(saved=={"tick":saved["tick"],"body":str(body)} and type(saved["tick"]) is int
         and all(by[x]=={} for x in END),"native_close")
    ticks.append(saved["tick"])
    need(ticks[0]>0 and ticks[0]<ticks[1] and ticks[1]==ticks[2],"order_tick")
    observe("receipt_values")
    world=game/"saves"/name
    players=world/"playerdata"
    lock=world/"session.lock"
    need(world.is_dir() and world.resolve()==world and players.resolve()==players
         and [p.name for p in world.parent.iterdir()]==[name] and lock.resolve()==lock
         and lock.is_file() and lock.stat().st_size==3 and not_locked(lock),"native_lock")
    observe("locks")
    policy=world/"serverconfig"
    need(policy.resolve()==policy and all(not p.exists() and not p.is_symlink() for p in
          (policy/"worksite-observer.json",policy/"enrichment-locator-host-v1",world/f"craftai-bag-{owner}-{body}.bin")),
         "fixture_policy_or_ledger")
    observe("policy_absent")
    data=nbt(world/"level.dat")["Data"]
    bodydata=nbt(players/f"{body}.dat")
    need(data["LevelName"]==name and data["GameType"]==1 and not data["allowCommands"]
         and data["WorldGenSettings"]["dimensions"]["minecraft:overworld"]["generator"]["type"]=="minecraft:flat","actual_world")
    need(bodydata["Dimension"]=="minecraft:overworld" and uuid.UUID(bytes=struct.pack(">4i",*bodydata["UUID"]))==body,
         "actual_body")
    observe("nbt_checked")
    inv=bodydata["Inventory"]
    need(type(inv) is list and len(inv)<=41,"actual_slots")
    slots={}; counts=Counter()
    for row in inv:
        i=row["Slot"]
        if type(i) is int and 0<=i<36:
            name,count=row["id"],row["count"]
            need(i not in slots and type(count) is int and count>0 and re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+",name),"slot")
            slots[i]=(name,count); counts[name]+=count
    need(slots.get(0)==("minecraft:iron_ore",1) and counts["minecraft:iron_ore"]==1
         and counts["mekanism:dust_iron"]==0 and not_locked(lock),"read_only")
    observe("inventory_checked")
    return proof
