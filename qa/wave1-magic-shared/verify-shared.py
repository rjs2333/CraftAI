#!/usr/bin/env python3
"""Independent clean-exit save check; prints only fixed stages and case statuses."""
import json
from pathlib import Path
import re
import struct
import sys
import uuid
from read_native import nbt, not_locked

CASES = (
    ("ars_stock","effective_exact",(8,0,1)),
    ("occultism_wormhole","effective_definition",(6,"item",1)),
    ("probe_if_absent","mod_unavailable",(-1,-1)),
    ("ars_copy_components","unsupported_recipe",(0,-1,-1)),
    ("occultism_dragon","effective_definition",(8,"entity",1)),
    ("probe_bees_absent","mod_unavailable",(-1,-1)),
    ("occultism_unsupported","unsupported_recipe",(0,"",-1)),
    ("occultism_missing","missing_recipe",(0,"",-1)),
    ("probe_bag_lookup","unknown",(-1,-1)),
    ("ars_denied","unavailable",(0,-1,-1)),
    ("occultism_denied","unavailable",(0,"",-1)),
)
AUTHORIZED = len(CASES)-2
EVENTS = ["launch","summoned",*(["verified"]*AUTHORIZED),"revoked","verified","verified","saved"]
KEY = re.compile(r"[a-z0-9_.-]+:[a-z0-9_./-]+")

def need(ok, code):
    if not ok: raise ValueError(code)

def strict(pairs):
    out = {}
    for k,v in pairs:
        need(k not in out,"duplicate_receipt_key")
        out[k]=v
    return out

def main(game, run):
    need(re.fullmatch(r"[a-f0-9]{16}",run), "bad_run")
    game = game.resolve(strict=True)
    log = game/"craftai-wave-private.jsonl"
    need(log.is_file() and not log.is_symlink() and log.stat().st_size < 128*1024,"bad_receipt_file")
    events = [json.loads(line,object_pairs_hook=strict) for line in log.read_text().splitlines()]
    need(all(set(e)=={"event","data"} for e in events),"bad_event_shape")
    need([e["event"] for e in events]==EVENTS,"wrong_event_sequence")
    launch, arm = [events[i]["data"] for i in (0,1)]
    last = events[-1]["data"]
    world_name = f"craftai-wave-shared-{run}"
    need(launch==dict(run=run,world=world_name,zero_model=True,loader="21.1.267",suite="ars_occultism_readonly"),
         "wrong_launch_evidence")
    owner, body = [uuid.UUID(arm[x]) for x in ("owner","body")]
    need(owner!=body and str(owner)==last["owner"] and str(body)==last["body"]
         and last["zero_model"] is True and last["cases"]==len(CASES) and last["all_same_world"] is True,
         "wrong_save_attestation")
    verified = [e["data"] for e in events if e["event"]=="verified"]
    revoked = next(e["data"]["tick"] for e in events if e["event"]=="revoked")
    previous = -1
    for i,((case,status,expected),row) in enumerate(zip(CASES,verified,strict=True)):
        r = row["result"]
        t,u = row["armed_tick"],row["verified_tick"]
        need(type(t) is int and type(u) is int and previous<t<=u<t+600,"bad_case_tick")
        need(row["case"]==case==r["caseId"] and row["denied"] is (i>=AUTHORIZED)
             and ((u<revoked) if i<AUTHORIZED else (t>=revoked)), "wrong_case_policy_epoch")
        need(r["status"]==status and r["luaCalls"]==1 and r["inventoryUnchanged"] is True,"wrong_case_result")
        got = ((r["pedestalRows"],r["declaredSource"],r["declaredOutputCount"]) if case.startswith("ars_")
               else (r["primary"],r["secondary"]) if case.startswith("probe_")
               else (r["ingredientRows"],r["outcomeKind"],r["declaredCount"]))
        need(got==expected,"wrong_case_data")
        previous=u
    saves = game/"saves"
    world = saves/world_name
    need(not saves.is_symlink() and world.is_dir() and not world.is_symlink()
         and len([p for p in saves.iterdir() if p.is_dir()])==1
         and not_locked(world/"session.lock"), "world_or_lock_invalid")
    pd = world/"playerdata"
    need(pd.is_dir() and not pd.is_symlink(),"saved_player_folder")
    p = pd/(str(body)+".dat")
    level, companion = nbt(world/"level.dat")["Data"], nbt(p)
    need(level["GameType"]==1 and not level["allowCommands"] and level["LevelName"]==world_name
         and companion["Dimension"]=="minecraft:overworld"
         and uuid.UUID(bytes=struct.pack(">4i",*companion["UUID"]))==body,
         "wrong_native_world_or_player")
    expected_slots = last["slots"]
    inv = companion["Inventory"]
    need(type(expected_slots) is list and len(expected_slots)<=36 and type(inv) is list and len(inv)<=41,
         "bad_inventory_list")
    slots = {}
    for row in inv:
        i=row["Slot"]
        if type(i) is int and 0<=i<36:
            item,count=row["id"],row["count"]
            need(i not in slots and KEY.fullmatch(item) and type(count) is int and count>0,
                 "duplicate_or_invalid_native_slot")
            slots[i]={"slot":i,"item":item,"count":count}
    need(expected_slots==[slots[i] for i in sorted(slots)],"saved_companion_inventory_mismatch")
    policy = world/"serverconfig"/"worksite-observer.json"
    need(policy.is_file() and not policy.is_symlink() and policy.stat().st_size<8192,"final_policy_missing")
    need(json.loads(policy.read_text(),object_pairs_hook=strict)=={
        "isolated_fixture":True,"enabled":False,"owner":str(owner),"dimension":"minecraft:overworld",
        "companions":[str(body)],"sites":[],"radius":6,"bag_ledger_enabled":True}, "final_policy_rebind_or_enabled")
    need(not (world/f"craftai-bag-{owner}-{body}.bin").exists(),"bag_lookup_mutated_history")
    need(not_locked(world/"session.lock"),"world_lock_changed")
    print("PASS shared_native_one_world_verified_and_saved")
    for case,status,_ in CASES: print(f"PASS {case} {status}")

if __name__=="__main__":
    if len(sys.argv)!=3:
        raise SystemExit("usage: verify-shared.py CLEAN_EXIT_GAME_DIR RUN_ID")
    try:
        main(Path(sys.argv[1]),sys.argv[2])
    except Exception:
        # This process boundary handles untrusted save/JSON data. Decoder errors
        # (including zlib.error, EOFError and RecursionError) may expose private
        # paths or data; fail closed without printing the underlying exception.
        print("FAIL shared_native_verification",file=sys.stderr)
        raise SystemExit(1) from None
