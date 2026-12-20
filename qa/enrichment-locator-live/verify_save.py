#!/usr/bin/env python3
"""Read only the closed locator fixture's native evidence. Never print its raw log or identities."""
from collections import Counter
import json
from pathlib import Path
import re
import struct
import sys
import uuid

from read_native import need, nbt, not_locked

STAGES=["launch","summoned","staged","cold","warm","changed","revoked","saved"]
PACK="file/craftai-locator-override"
TARGET="mekanism:dust_iron"


def strict(pairs):
    d=dict(pairs)
    need(len(d)==len(pairs),"duplicate")
    return d


def closeout(game,run):
    need(re.fullmatch(r"[a-f0-9]{16}",run),"run")
    f=game/"locator-native-private.jsonl"
    need(f.is_file() and not f.is_symlink() and 0<f.stat().st_size<16000,"log")
    rows=[json.loads(l,object_pairs_hook=strict) for l in f.read_text().splitlines()]
    need([r["event"] for r in rows]==STAGES and all(set(r)=={"event","data"} for r in rows),"order")
    launch,summon,stage,cold,warm,changed,deny,saved=[r["data"] for r in rows]
    name="craftai-locator-native-"+run
    need(launch=={"run":run,"world":name,"neo":"21.1.267","models":0}
         and type(launch["models"]) is int,"profile")
    ticks=[r["tick"] for r in (stage,cold,warm,changed,deny,saved)]
    need(all(type(t) is int and 0<t<2**53 for t in ticks) and ticks==sorted(set(ticks)),"tick_order")
    owner,body=uuid.UUID(summon["owner"]),uuid.UUID(summon["companion"])
    need(owner!=body and summon=={"owner":str(owner),"companion":str(body)},"identity")
    need(cold=={"tick":ticks[1],"directory_calls":1,"recipe_calls":1,"registration_calls":1,
                "bridge_samples":1,"input":"minecraft:iron_ore"},"cold")
    need(warm=={"tick":ticks[2],"recall_calls":1,"bridge_samples":2,"input":"minecraft:iron_ore"},"warm")
    need(changed=={"tick":ticks[3],"recall_calls":1,"bridge_samples":3,"same_recipe":True,"input":"minecraft:iron_nugget"}
         and changed["same_recipe"] is True,"changed")
    need(deny=={"tick":ticks[4],"bridge_samples":3,"reads_after_revoke":0},"revocation")
    for r in (cold,warm,changed,deny):
        need(all(type(v) is int for k,v in r.items() if k.endswith(("_calls","_samples","_revoke"))),"count_type")
    need(saved=={"tick":ticks[5],"owner":str(owner),"companion":str(body),"world":name,"pack":PACK,"models":0}
         and type(saved["models"]) is int,"saved_trace")
    world=game/"saves"/name
    players=world/"playerdata"
    lock=world/"session.lock"
    need(world.is_dir() and not world.is_symlink() and not world.parent.is_symlink()
         and [p.name for p in world.parent.iterdir()]==[name] and players.is_dir() and not players.is_symlink()
         and not_locked(lock),"single_closed_world")
    data=nbt(world/"level.dat")["Data"]
    companion=nbt(players/f"{body}.dat")
    need(data["LevelName"]==name and data["GameType"]==1 and not data["allowCommands"]
         and data["WorldGenSettings"]["dimensions"]["minecraft:overworld"]["generator"]["type"]=="minecraft:flat"
         and PACK in data["DataPacks"]["Enabled"],"actual_saved_world")
    need(uuid.UUID(bytes=struct.pack(">4i",*companion["UUID"]))==body and companion["Dimension"]=="minecraft:overworld",
         "actual_saved_body")
    inventory=companion["Inventory"]
    need(type(inventory) is list and len(inventory)<=41,"actual_saved_inventory")
    ids=Counter(); slots={}
    for item in inventory:
        i=item["Slot"]
        if type(i) is int and 0<=i<36:
            rid,count=item["id"],item["count"]
            need(i not in slots and type(count) is int and count>0 and re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+",rid),"invalid_saved_slot")
            slots[i]=(rid,count); ids[rid]+=count
    need(slots[0]==("minecraft:iron_ore",1) and slots[1]==("minecraft:iron_nugget",1)
         and ids["minecraft:iron_ore"]==ids["minecraft:iron_nugget"]==1 and ids[TARGET]==0,"native_inventory_changed")
    policy_path=world/"serverconfig"/"worksite-observer.json"
    need(policy_path.is_file() and not policy_path.is_symlink() and policy_path.stat().st_size<4096,"native_policy")
    policy=json.loads(policy_path.read_text(),object_pairs_hook=strict)
    sites=policy.get("sites")
    need(policy=={"isolated_fixture":True,"enabled":False,"owner":str(owner),"dimension":"minecraft:overworld",
                  "companions":[str(body)],"sites":sites,"radius":6,"bag_ledger_enabled":True}
         and policy["enabled"] is False and policy["bag_ledger_enabled"] is True and type(sites) is list and len(sites)==1
         and set(sites[0])=={"x","y","z","kind","block"} and sites[0]["kind"]=="station"
         and sites[0]["block"]=="mekanism:enrichment_chamber"
         and all(type(sites[0][a]) is int for a in ("x","y","z"))
         and not (world/f"craftai-bag-{owner}-{body}.bin").exists() and not_locked(lock),"revocation_or_close")
    return {"result":"pass","neo":"21.1.267","one_fresh_creative_flat_closed_world":True,"actual_native_bridge_reads":3,
            "same_id_native_reload":True,"revoked_zero_fresh_reads":True,"same_bag_and_lock":True,
            "cold_find_plus_read":2,"warm_recall_with_read":1,"reload_recall_with_read":1,"register_calls":1,
            "first_revisit_net_saving":0,"model_requests":0,"live_lua_calls":0,"autonomous_learning_tested":False}


if __name__=="__main__":
    try: print(json.dumps(closeout(Path(sys.argv[1]),sys.argv[2]),sort_keys=True,separators=(",",":")))
    except Exception: raise SystemExit("FAIL native_locator_closeout") from None
