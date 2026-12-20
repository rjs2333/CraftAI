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
from derive import OLD
sys.path.insert(0,str(OLD))
try:
    from read_native import need, nbt, not_locked
finally:
    sys.path.pop(0)

CASES={"cancelled":False,"owner_read":True,"owner_recall":True,"wrong_site":False,"withdrawn":False}
END=("close_started","native_stopping","native_stopped","close_returned")


def strict(pairs):
    d=dict(pairs)
    need(len(d)==len(pairs),"duplicate")
    return d


def closeout(game,run,observe=lambda _phase:None):
    need(game.is_absolute() and game.resolve()==game and re.fullmatch(r"[a-f0-9]{16}",run),"preflight")
    name="locator-owner-profile-"+run
    file=game/"owner-lua-control"/"private.jsonl"
    need(file.resolve()==file,"receipt")
    fd=os.open(file,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as private:
        meta=os.fstat(private.fileno())
        need(stat.S_ISREG(meta.st_mode) and meta.st_uid==os.getuid()
             and stat.S_IMODE(meta.st_mode)==0o600,"receipt")
        raw=private.read(8193)
    need(0<len(raw)<=8192 and raw.endswith(b"\n"),"receipt")
    rows=[json.loads(line,object_pairs_hook=strict) for line in raw.decode("ascii").splitlines()]
    need(all(set(r)=={"event","data"} for r in rows)
         and [r["event"] for r in rows]==["launch","staged","unconfirmed_a_valid","cancelled","fixture_pose_ready",
            "fixture_after_confirm_input","owner_read","owner_recall","fixture_other_site_ready",
            "wrong_site","withdrawal_input","withdrawn","saved",*END],"order")
    observe("receipt_order")
    by={r["event"]:r["data"] for r in rows}
    need(by["launch"]=={"world":name,"models":0} and type(by["launch"]["models"]) is int,"thin")
    keys=by["staged"]
    owner,body=uuid.UUID(keys["owner"]),uuid.UUID(keys["body"])
    need(owner!=body and keys=={"owner":str(owner),"body":str(body)},"body")
    unconfirmed=by["unconfirmed_a_valid"]
    need(set(unconfirmed)=={"same_live_a","owner_not_confirmed"} and all(v is True for v in unconfirmed.values()),"unconfirmed_a")
    ready=by["fixture_pose_ready"]; granted=by["fixture_after_confirm_input"]
    need(set(ready)=={"same_body","near","far_control_rejected","no_movement","stable_ticks"}
         and all(ready[k] is True for k in ("same_body","near","far_control_rejected","no_movement"))
         and type(ready["stable_ticks"]) is int and ready["stable_ticks"]==4
         and set(granted)=={"same_body","near","no_movement"} and all(v is True for v in granted.values()),
         "fixture_native_pose")
    other=by["fixture_other_site_ready"]
    need(set(other)=={"same_native_alternative","near_and_visible","powered_and_dual_acl"}
         and all(v is True for v in other.values()),"fixture_alternative")
    withdrew=by["withdrawal_input"]
    need(set(withdrew)=={"physical_f7","same_live_a","within_20s"} and all(v is True for v in withdrew.values()),"withdrawal")
    ticks=[]
    for ident,current in CASES.items():
        row=by[ident]
        need(set(row)=={"tick","current","sdk_ok","access","before_expiry"} and type(row["tick"]) is int
             and row["current"] is current and row["sdk_ok"] is True and row["before_expiry"] is True
             and row["access"]==("recall" if ident=="owner_recall" else "read"),"public_callback")
        ticks.append(row["tick"])
    saved=by["saved"]
    need(saved=={"tick":saved["tick"],"body":str(body)} and type(saved["tick"]) is int
         and all(by[x]=={} for x in END),"native_close")
    ticks.append(saved["tick"])
    need(ticks==sorted(set(ticks)) and ticks[0]>0,"order_tick")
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
    return {"scope":"production_owner_to_lua_profile_267/v1","real_lua_calls":5,
            "current_recipe_positive_receipts":2,"refused_reads":3,"real_f7_observed_before_expiry":True,
            "native_closed_and_stock_unchanged":True,"model_calls":0,
            "internal_recipe_getter_counts_observed":False,"autonomous_learning_tested":False}
