"""Closed one-world native save and fixed receipts only; never emit identities or old logs."""
from collections import Counter
import json
from pathlib import Path
import re
import struct
import sys
import uuid

from read_native import need, nbt, not_locked

CASES={
    "cancelled":(False,0,False,0),
    "owner_read":(True,1,True,0),
    "owner_recall":(True,2,True,0),
    "wrong_site":(False,2,True,0),
    "withdrawn":(False,2,False,1),
}
END=("close_started","native_stopping","native_stopped","close_returned")


def strict(pairs):
    d=dict(pairs)
    need(len(d)==len(pairs),"duplicate")
    return d


def closeout(game,run,observe=lambda _phase:None):
    need(game.is_absolute() and game.resolve()==game and re.fullmatch(r"[a-f0-9]{16}",run),"preflight")
    name="locator-owner-lua-"+run
    file=game/"owner-lua-control"/"private.jsonl"
    need(file.resolve()==file and file.is_file() and 0<file.stat().st_size<8192,"receipt")
    rows=[json.loads(x,object_pairs_hook=strict) for x in file.read_text().splitlines()]
    need(all(set(r)=={"event","data"} for r in rows)
         and [r["event"] for r in rows]==["launch","staged","cancelled","fixture_pose_ready",
            "fixture_pose_at_approval","owner_read","owner_recall","fixture_other_site_ready",
            "wrong_site","withdrawn","saved",*END],"order")
    observe("receipt_order")
    by={r["event"]:r["data"] for r in rows}
    need(by["launch"]=={"world":name,"models":0} and type(by["launch"]["models"]) is int,"thin")
    keys=by["staged"]
    owner,body=uuid.UUID(keys["owner"]),uuid.UUID(keys["body"])
    need(owner!=body and keys=={"owner":str(owner),"body":str(body)},"body")
    ready=by["fixture_pose_ready"]; granted=by["fixture_pose_at_approval"]
    need(set(ready)=={"same_body","near","far_control_rejected","no_movement","stable_ticks"}
         and all(ready[k] is True for k in ("same_body","near","far_control_rejected","no_movement"))
         and type(ready["stable_ticks"]) is int and ready["stable_ticks"]==4
         and set(granted)=={"same_body","near","no_movement"} and all(v is True for v in granted.values()),
         "fixture_native_pose")
    other=by["fixture_other_site_ready"]
    need(set(other)=={"same_native_alternative","near_and_visible","powered_and_dual_acl"}
         and all(v is True for v in other.values()),"fixture_alternative")
    ticks=[]
    for ident,(current,native,bound,withdrawals) in CASES.items():
        row=by[ident]
        need(row=={"tick":row["tick"],"current":current,"native":native,"bound":bound,"withdrawals":withdrawals}
             and all(type(row[x]) is int for x in ("tick","native","withdrawals"))
             and all(type(row[x]) is bool for x in ("current","bound")),"callback")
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
         and [p.name for p in world.parent.iterdir()]==[name] and not_locked(lock),"native_lock")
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
    return {"scope":"native_owner_to_lua_seam/v1","published_recipe_reads":2,"real_lua_calls":5,
            "new_owner_read_and_recall":True,"cancel_wrong_site_and_explicit_withdrawal_zero_native":True,
            "owner_withdrawal_event":1,"native_closed_and_stock_unchanged":True,"model_calls":0,
            "physical_world_switch_tested":False,"autonomous_learning_tested":False}


if __name__=="__main__":
    try: print(json.dumps(closeout(Path(sys.argv[1]),sys.argv[2]),sort_keys=True,separators=(",",":")))
    except Exception: raise SystemExit("FAIL owner_lua_seam_closeout") from None
