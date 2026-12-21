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
from derive_live import OLD
import scorer
sys.path.insert(0,str(OLD.parent/"enrichment-owner-lua-seam"))
try:
    from read_native import need, nbt, not_locked
finally:
    sys.path.pop(0)

CASES={"cancelled":False,"cold":True,"warm":True,"changed":True,"withdrawn":False}
TARGET="mekanism:dust_iron"
IRON="mekanism:processing/iron/dust/from_ore"
MATERIALS=("minecraft:iron_ore","minecraft:iron_ore","minecraft:iron_nugget")
END=("close_started","native_stopping","native_stopped","close_returned")


def strict(pairs):
    d=dict(pairs)
    need(len(d)==len(pairs),"duplicate")
    return d


def closeout(game,run,observe=lambda _phase:None):
    need(game.is_absolute() and game.resolve()==game and re.fullmatch(r"[a-f0-9]{16}",run),"preflight")
    name="locator-blind-local-"+run
    file=game/"owner-lua-control"/"private.jsonl"
    need(file.resolve()==file,"receipt")
    fd=os.open(file,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
    with os.fdopen(fd,"rb") as private:
        meta=os.fstat(private.fileno())
        need(stat.S_ISREG(meta.st_mode) and meta.st_uid==os.getuid()
             and stat.S_IMODE(meta.st_mode)==0o600,"receipt")
        raw=private.read(8193)
    need(0<len(raw)<=8192 and raw.endswith(b"\n"),"receipt")
    rows=[json.loads(line,object_pairs_hook=strict) for line in raw.decode("utf-8","strict").split("\n")[:-1]]
    need(all(set(r)=={"event","data"} for r in rows)
         and [r["event"] for r in rows]==["launch","staged","unconfirmed_a_valid","cancelled","fixture_pose_ready",
            "fixture_after_confirm_input","native_cold","cold","native_warm","warm","native_changed","changed",
            "withdrawal_input","withdrawn","saved",*END],"order")
    observe("receipt_order")
    by={r["event"]:r["data"] for r in rows}
    need(by["launch"]=={"world":name,"models":0,"actor":"local_substitute","goal":scorer.GOAL} and type(by["launch"]["models"]) is int,"thin")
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
    withdrew=by["withdrawal_input"]
    need(set(withdrew)=={"physical_f7","same_live_a","within_20s"} and all(v is True for v in withdrew.values()),"withdrawal")
    ticks=[]
    for ident,current in CASES.items():
        row=by[ident]
        need(set(row)=={"tick","dispatchTick","current","sdk_ok","access","before_expiry"}
             and type(row["tick"]) is type(row["dispatchTick"]) is int and 0<row["dispatchTick"]<row["tick"]
             and row["current"] is current and row["sdk_ok"] is True and row["before_expiry"] is True
             and row["access"]==("recall" if ident in {"warm","changed"} else "read"),"public_callback")
        if ticks: need(row["dispatchTick"]>ticks[-1],"interleaved_sdk_receipt")
        ticks.append(row["tick"])
    observations=[]
    plan={}
    for i,(arm,material) in enumerate(zip(scorer.ARMS,MATERIALS,strict=True)):
        actual=by["native_"+arm]; sdk=by[arm]
        want_gen=1 if arm=="changed" else 0
        need(actual=={"tick":sdk["dispatchTick"],"generation":want_gen,"id":IRON,"material":material,"units":2,
             "same_body_and_station":True,"opposite_input_rejected":True}
             and all(type(actual[k]) is int for k in ("tick","generation","units"))
             and actual["same_body_and_station"] is True and actual["opposite_input_rejected"] is True,
             "same_live_station_recipe_evidence")
        point=scorer.Fact("one_verified_local_world","one_verified_native_station",want_gen,actual["tick"],
                          i+1,actual["id"],actual["material"],actual["units"])
        observations.append(point)
        # SDK output was checked by the actual script callback. The final choice is local/synthetic, not a model answer.
        plan[arm]=[scorer.read_row(id=arm+"-sdk",arm=arm,tick=sdk["tick"],api=sdk["access"],status="current",fact=point),
                   scorer.decision_row(id=arm+"-substitute",arm=arm,tick=sdk["tick"],receipt=arm+"-sdk",
                                       material=point.material,units=point.units)]
    evaluated=scorer.evaluate(tuple(observations),plan)
    need(evaluated["verified_offline_recall_in_both_revisits"] and evaluated["net_offline_steps_after_record_cost"]==0 and
         [r["accepted"] for r in evaluated["cases"]]==[1,1,1],"scorer_disagrees")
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
    pack=world/"datapacks"/"craftai-blind-fixture-override"
    datapack=pack/"data/mekanism/recipe/processing/iron/dust/from_ore.json"
    need(pack.resolve()==pack and datapack.resolve()==datapack and datapack.is_file()
         and 0<datapack.stat().st_size<1024 and "file/"+pack.name in data["DataPacks"]["Enabled"]
         and json.loads(datapack.read_text(),object_pairs_hook=strict)=={"type":"mekanism:enriching",
               "input":{"count":1,"item":"minecraft:iron_nugget"},"output":{"count":2,"id":TARGET}},"changed_pack")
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
    need(slots.get(0)==("minecraft:iron_ore",1) and slots.get(1)==("minecraft:iron_nugget",1)
         and counts["minecraft:iron_ore"]==counts["minecraft:iron_nugget"]==1 and counts[TARGET]==0 and not_locked(lock),"read_only")
    observe("inventory_checked")
    return {"scope":"blind_local_substitute_native_sdk_267/v1","real_model_calls":0,
            "local_scripted_actor":True,"real_lua_calls":5,"same_id_material_changed":True,
            "real_native_sdk_scored_arms":3,"steps":[1,1,1],"net_locator_steps":0,
            "native_closed_and_stock_unchanged":True,"true_model_learning_demonstrated":False}
