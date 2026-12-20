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

CASES={
    "control_cold":(2,1,1), "control_repeat":(2,1,2), "auto_cold":(2,1,3), "auto_warm":(1,1,4),
    "explicit_b_off":(1,0,4), "explicit_b_on":(1,1,5), "changed":(1,1,6),
    "rebuild":(2,1,7), "revoked":(2,0,7),
}
STAGES=["launch","summoned","staged",*CASES,"saved"]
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
    sequence={r["event"]:r["data"] for r in rows}
    launch,summon,saved=(sequence[k] for k in ("launch","summoned","saved"))
    name="craftai-locator-auto-"+run
    need(launch=={"run":run,"world":name,"neo":"21.1.267","models":0}
         and type(launch["models"]) is int,"profile")
    ticks=[sequence[k]["tick"] for k in ("staged",*CASES,"saved")]
    need(all(type(t) is int and 0<t<2**53 for t in ticks) and ticks==sorted(set(ticks)),"tick_order")
    owner,body=uuid.UUID(summon["owner"]),uuid.UUID(summon["companion"])
    need(owner!=body and summon=={"owner":str(owner),"companion":str(body)},"identity")
    for name_case,(steps,news,seen) in CASES.items():
        got=sequence[name_case]
        expected={"tick":got["tick"],"visible_steps":steps,"new_native_samples":news,
                  "native_samples":seen,"registration_calls":0}
        if name_case=="rebuild": expected["old_locator_samples"]=0
        if name_case=="revoked": expected.update(stock_reads_after_revoke=0,comparator_reads_after_revoke=0)
        need(got==expected and all(type(x) is int for x in got.values()),"case_contract")
    need(saved=={"tick":ticks[-1],"owner":str(owner),"companion":str(body),"world":name,"pack":PACK,"models":0}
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
         and policy["enabled"] is False and policy["bag_ledger_enabled"] is True and type(sites) is list and len(sites)==2
         and all(set(site)=={"x","y","z","kind","block"} and site["kind"]=="station"
                 and site["block"]=="mekanism:enrichment_chamber"
                 and all(type(site[a]) is int for a in ("x","y","z")) for site in sites)
         and len({(q["x"],q["y"],q["z"]) for q in sites})==2
         and not (world/f"craftai-bag-{owner}-{body}.bin").exists() and not_locked(lock),"revocation_or_close")
    visible=lambda keys:[sequence[k]["visible_steps"] for k in keys]
    control=visible(("control_cold","control_repeat")); automated=visible(("auto_cold","auto_warm"))
    return {"result":"pass","neo":"21.1.267","one_fresh_creative_flat_closed_world":True,
            "one_native_bridge_and_two_isolated_stores":True,"distinct_same_type_sites":2,
            "actual_native_bridge_samples":sequence["revoked"]["native_samples"],"same_id_native_reload":True,
            "explicit_b_unpowered_samples":sequence["explicit_b_off"]["new_native_samples"],"explicit_b_powered_read":True,
            "same_cell_rebuild_old_locator_samples":sequence["rebuild"]["old_locator_samples"],
            "revoked_zero_fresh_reads":True,"same_bag_and_lock":True,"control_steps":control,
            "auto_steps":automated,"auto_register_calls":0,"first_revisit_net_saving":sum(control)-sum(automated),
            "model_requests":0,"live_lua_calls":0,"autonomous_learning_tested":False}



if __name__=="__main__":
    try: print(json.dumps(closeout(Path(sys.argv[1]),sys.argv[2]),sort_keys=True,separators=(",",":")))
    except Exception: raise SystemExit("FAIL native_locator_closeout") from None
