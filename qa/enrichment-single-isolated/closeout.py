"""Adapt only the previous pinned closed-save checker to a one-read lane."""
from pathlib import Path
import sys
import os,stat,fcntl,hashlib,gzip,io
from safe_tree import root_fd,directory,load,lock_free,absent
from derive_single import BASE, NEW_ALIAS, OLD_ALIAS, base, rep

RAW=base("closeout.py","efa148e1f8c58367a7e8135efbccaef0712f6af6e30b70bf48c75b2ded99b201").decode()
RAW=RAW.replace(OLD_ALIAS,NEW_ALIAS).replace("local_substitute","keyless_fifo_single")
RAW=rep(RAW,'CASES={"cancelled":False,"cold":True,"warm":True,"changed":True,"withdrawn":False}',
            'CASES={"cancelled":False,"cold":True,"withdrawn":False}')
RAW=rep(RAW,'"native_cold","cold","native_warm","warm","native_changed","changed",\n            "withdrawal_input","withdrawn","saved",*END',
            '"native_cold","cold","read_window","withdrawal_input","withdrawn","revoke_window","saved",*END')
a=RAW.index('    observations=[]'); b=RAW.index('    saved=by["saved"]',a)
RAW=RAW[:a]+'''    actual,sdk=by["native_cold"],by["cold"]
    need(actual=={"tick":sdk["dispatchTick"],"generation":0,"id":IRON,"material":"minecraft:iron_ore","units":2,
                  "same_body_and_station":True,"opposite_input_rejected":True}
         and all(type(actual[k]) is int for k in ("tick","generation","units"))
         and actual["same_body_and_station"] is True and actual["opposite_input_rejected"] is True,"native_comparator")
    read,deny=by["read_window"],by["revoke_window"]
    need(read.keys()=={"since_yes_ms"} and deny.keys()=={"dispatch_f7_since_yes_ms","denial_since_yes_ms"}
         and all(type(n) is int for n in (*read.values(),*deny.values()))
         and 0<=read["since_yes_ms"]<=deny["dispatch_f7_since_yes_ms"]<=deny["denial_since_yes_ms"]<20_000,"elapsed_guard")
'''+RAW[b:]
a=RAW.index('def closeout(');z=RAW.index('    rows=',a)
RAW=RAW[:a]+'''def closeout_fd(game,run,observe=lambda _phase:None):
    need(re.fullmatch(r"[a-f0-9]{16}",run),"preflight")
    name="locator-single-isolated-"+run
    with directory(game,"owner-lua-control") as control:
        raw=load(control,"private.jsonl",8192,0o600)
    need(raw.endswith(b"\\n"),"receipt")
'''+RAW[z:]
a=RAW.index('    world=game/');z=RAW.index('    need(bodydata["Dimension"]',a)
RAW=RAW[:a]+'''    with directory(game,"saves") as saves, directory(saves,name) as world:
        need(os.listdir(saves)==[name] and lock_free(world,not_locked),"native_lock")
        observe("locks")
        need(absent(world,f"craftai-bag-{owner}-{body}.bin"),"fixture_policy_or_ledger")
        if not absent(world,"serverconfig"):
            with directory(world,"serverconfig") as policy:
                need(all(absent(policy,key) for key in ("worksite-observer.json","enrichment-locator-host-v1")),
                     "fixture_policy_or_ledger")
        observe("policy_absent")
        data=nbt_saved(world,"level.dat","level",observe)
        observe("level_root_fields")
        data=data["Data"]
        observe("player_directory")
        with directory(world,"playerdata") as players:
            bodydata=nbt_saved(players,f"{body}.dat","player",observe)
        observe("world_metadata")
        need(data["LevelName"]==name and data["GameType"]==1 and not data["allowCommands"]
             and data["WorldGenSettings"]["dimensions"]["minecraft:overworld"]["generator"]["type"]=="minecraft:flat","actual_world")
        observe("pack_directory")
        if not absent(world,"datapacks"):
            with directory(world,"datapacks") as packs:
                need(absent(packs,"craftai-blind-fixture-override"),"no_reload_pack")
        observe("pack_metadata")
        verified_pack_config(data)
        observe("lock_recheck")
        need(lock_free(world,not_locked),"native_lock")
    observe("player_identity")
'''+RAW[z:]
RAW=rep(RAW,'and counts[TARGET]==0 and not_locked(lock),','and counts[TARGET]==0,')
a=RAW.index('    return {"scope":')
RAW=RAW[:a]+'''    return {"scope":"single_native_sdk_isolated_267/v1","model_calls":0,"real_lua_calls":3,"natural_goal_cases":1,
            "read_only_pipeline":True,"reloaded":False,"warm_recall":False,
            "confirmed_input_to_sdk_ms":read["since_yes_ms"],"confirmed_input_to_f7_ms":deny["dispatch_f7_since_yes_ms"],
            "confirmed_input_to_denial_ms":deny["denial_since_yes_ms"],
            "guard_remaining_ms":20_000-deny["denial_since_yes_ms"],
            "owner_scope_nominal_remaining_lower_bound_ms":30_000-deny["denial_since_yes_ms"],
            "body_and_native_save_checked":True,
            "_private_sdk_tick":sdk["tick"],"_private_recipe":actual["id"],"_private_material":actual["material"],
            "_private_yield":actual["units"]}
'''
native=BASE.parent/"enrichment-owner-lua-seam"/"read_native.py"
native_bytes=native.read_bytes()
if hashlib.sha256(native_bytes).hexdigest()!="211c5d305525fbf82b0d3032fead09f652f4c676adfb9cb9733e4b4c6db21ab5": raise ValueError("wrong_native_reader")
native_source=native_bytes.decode()
native_source=rep(native_source,'''def nbt(path):
    need(path.is_file() and not path.is_symlink(), "not an exact native save file")
    with gzip.open(path) as compressed:
        raw = compressed.read(LIMIT + 1)
''','''def nbt(raw):
''')
scope={"__name__":"single_native_closeout","__file__":str(BASE/"closeout.py"),
       "directory":directory,"load":load,"lock_free":lock_free,"absent":absent}
sys.path.insert(0,str(BASE))
try:
    exec(compile(RAW,"single_native_closeout","exec"),scope)
    exact={}
    exec(compile(native_source,"bounded_native_reader","exec"),exact)
finally: sys.path.pop(0)


def not_locked(fd):
    flock=exact["Flock"]
    query=flock(fcntl.F_WRLCK,os.SEEK_SET,0,0,0)
    return flock.from_buffer_copy(fcntl.fcntl(fd,fcntl.F_GETLK,bytes(query))).type==fcntl.F_UNLCK


def nbt_saved(parent,name,kind,observe):
    if kind not in ("level","player"):
        raise ValueError("wrong_nbt_kind")
    observe(kind+"_file")
    try:
        packed=load(parent,name,2*1024*1024)
    except FileNotFoundError:
        observe(kind+"_missing")
        raise
    observe(kind+"_gzip")
    with gzip.open(io.BytesIO(packed)) as stream:
        raw=stream.read(exact["LIMIT"]+1)
    if len(raw)>exact["LIMIT"]:
        raise ValueError("native_save_too_large")
    observe(kind+"_parse")
    return exact["nbt"](raw)


OVERRIDE_PACK="file/craftai-blind-fixture-override"
PACK_LIMIT=512
PACK_NAME_MAX=256


def verified_pack_config(data):
    if type(data) is not dict:
        raise ValueError("pack_level_mapping")
    # Exact pinned WorldDataConfiguration.CODEC: only omission of the entire DataPacks key
    # means DataPackConfig.DEFAULT. Unlike the native lenient decoder, invalid present data
    # is suspicious in independent evidence and is never treated as a default.
    if "DataPacks" not in data:
        return ("vanilla",),()
    raw=data["DataPacks"]
    if type(raw) is not dict or raw.keys()!={"Enabled","Disabled"}:
        raise ValueError("pack_fields")
    result=[]
    for key in ("Enabled","Disabled"):
        entry=raw[key]
        if (type(entry) is not list or len(entry)>PACK_LIMIT or any(
            type(name) is not str or not name or len(name.encode("utf-8"))>PACK_NAME_MAX
            or any(ord(c)<32 or 127<=ord(c)<160 for c in name) for name in entry)):
            raise ValueError("pack_list")
        if OVERRIDE_PACK in entry:
            raise ValueError("no_reload")
        result.append(tuple(entry))
    return tuple(result)


scope.update(not_locked=not_locked,nbt_saved=nbt_saved,verified_pack_config=verified_pack_config)
closeout_fd=scope["closeout_fd"]


def closeout(game,run,observe=lambda _phase:None):
    with root_fd(game) as fd:
        return closeout_fd(fd,run,observe)


def for_report(closed,wire):
    tick,read,deny,recipe,material,yield_count=wire
    if (closed["_private_sdk_tick"],closed["confirmed_input_to_sdk_ms"],closed["confirmed_input_to_denial_ms"],
        closed["_private_recipe"],closed["_private_material"],closed["_private_yield"]) != (tick,read,deny,recipe,material,yield_count):
        raise ValueError("closed_wire_mismatch")
    return {k:v for k,v in closed.items() if not k.startswith("_private_")}
