#!/usr/bin/env python3
"""Check one closed .268 world. Output only fixed case results, no raw evidence."""
from pathlib import Path
import json
from importlib import import_module
import re
import struct
import sys
import uuid
from read_native import nbt,not_locked
from layout_native import get_chunk,blocks_at,named_block

HEAT=import_module("heat-closeout")
ARS=import_module("ars-source-closeout")
LEGACY=("mek_stock_crystallizing","effective_exact")
HEAT_STATUS=tuple((r[0],r[1]) for r in HEAT.CASES)
ARS_STATUS=tuple((r[0],r[1]) for r in ARS.CASES)
CASES=(("layout_powah","preview"),("layout_ars","preview"),("ae2_linked","observed"),("mek_sides_enrich","observed"),
       LEGACY,*HEAT_STATUS[:2],*ARS_STATUS[:4],("mek_sides_denied","unavailable"),HEAT_STATUS[2],ARS_STATUS[4])
AUTHORIZED=11
EVENTS=("launch","summoned",*("verified",)*AUTHORIZED,"revoked",*("verified",)*(len(CASES)-AUTHORIZED),"saved")
MEK="mekanism:enrichment_chamber"
STOCK={"config0":[1,1,1,1,1,1],"eject0":0,"config3":[1,1,4,8,1,1],"eject3":0}
BLUE="ae2:blue_smart_cable"
BUS="ae2:cable_bus"
DRIVE="ae2:drive"
KEY=re.compile(r"[a-z0-9_.-]+:[a-z0-9_./-]+")
ERRORS=frozenset(("receipt","same_world","wrong_case","layout_receipt","ae2_receipt","mek_receipt",
                  "native_lock","native_player","native_inventory","policy","layout_scene","ae2_scene","mek_scene","mek_heat_saved_proof","mek_legacy_receipt","native_decode",ARS.LABEL))

def need(ok, code):
    if not ok:raise ValueError(code)

def strict(rows):
    d={}
    for k,v in rows:
        need(k not in d,"receipt")
        d[k]=v
    return d

def anchor(raw,size,mod):
    need(type(raw) is dict and set(raw)=={"anchor","scene_count"} and type(raw["scene_count"]) is int
         and raw["scene_count"]==size and type(raw["anchor"]) is list and len(raw["anchor"])==3
         and all(type(n) is int and abs(n)<29_999_900 for n in raw["anchor"]),"native_decode")
    x,y,z=raw["anchor"]
    need(-62<=y<=318 and x%16==z%16==mod,"native_decode")
    return x,y,z

def scene_tiles(chunk,expected,blocks,code):
    need(all(named_block(chunk,pt)==kind for pt,kind in blocks.items()),code)
    tiles=chunk["block_entities"]
    need(type(tiles) is list and len(tiles)<=1024,code)
    got={}
    for item in tiles:
        pt=tuple(item[k] for k in ("x","y","z"))
        if pt not in blocks:continue
        need(pt not in got and pt in expected and item.get("id")==expected[pt],code)
        got[pt]=item
    need(set(got)==set(expected),code)
    return got

def layout_scene(chunk,at):
    expected,tiles=blocks_at(at)
    x,y,z=at
    expected[(x+1,y,z)]="minecraft:air" # This lane never stages the separate obstruction case.
    need(len(expected)==100,"layout_scene")
    scene_tiles(chunk,tiles,expected,"layout_scene")

def ae2_geometry(at):
    x,y,z=at
    expected={(x+dx,y+dy,z+dz):"minecraft:stone" if dy==-1 else "minecraft:air"
              for dx in range(-2,3) for dy in range(-1,2) for dz in range(-2,3)}
    tiles={(x-2,y,z):"ae2:creative_energy_cell",(x-1,y,z):"ae2:controller",
           (x,y,z):BUS,(x+1,y,z):BUS,(x+2,y,z):DRIVE}
    return expected|tiles,tiles

def ae2_scene(chunk,at):
    expected,tiles=ae2_geometry(at)
    need(len(expected)==75,"ae2_scene")
    got=scene_tiles(chunk,tiles,expected,"ae2_scene")
    for p,t in got.items():
        if t["id"]==BUS:
            need(t["cable"]["id"]==BLUE and all(s not in t for s in ("east","west","up","down","north","south")),"ae2_scene")
        if t["id"]==DRIVE:
            need(t["inv"]=={f"item{i}":{} for i in range(10)},"ae2_scene")

def mek_scene(chunk,pos):
    need(named_block(chunk,pos)==MEK,"mek_scene")
    x,y,z=pos
    section=next(s["block_states"] for s in chunk["sections"] if s["Y"]==y//16)
    # Read just this block's palette state, independently of the Java receipt.
    palette=section["palette"]
    width=max(4,(len(palette)-1).bit_length())
    per=64//width
    i=((y%16)*16+(z%16))*16+x%16
    j=0 if len(palette)==1 else (section["data"][i//per]>>((i%per)*width))&((1<<width)-1)
    need(palette[j].get("Properties",{}).get("facing")=="east","mek_scene")
    got=scene_tiles(chunk,{pos:MEK},{pos:MEK},"mek_scene")[pos]
    need(got.get("component_config")==STOCK,"mek_scene")

def check_outcomes(events):
    verified=[e["data"] for e in events if e["event"]=="verified"]
    proof=next(e["data"] for e in events if e["event"]=="revoked")
    need(type(proof) is dict and set(proof)=={"tick","scope_unchanged"}
         and proof["scope_unchanged"] is True and type(proof["tick"]) is int,"wrong_case")
    revoked=proof["tick"]
    last=-1
    heat_rows=[]
    for i,((case,status),row) in enumerate(zip(CASES,verified,strict=True)):
        r=row["result"]; a,b=row["armed_tick"],row["verified_tick"]
        need(type(a) is int and type(b) is int and last<a<=b<a+600 and row["case"]==r["caseId"]==case
              and row["denied"] is (i>=AUTHORIZED) and ((b<revoked) if i<AUTHORIZED else (a>=revoked)),"wrong_case")
        if (case,status)==LEGACY:
            need(HEAT.strict_same(r,dict(caseId=case,status=status,luaCalls=1,amount=1000,resultCount=1,nativeRecipeUnchanged=True)),
                 "mek_legacy_receipt")
            last=b
            continue
        if (case,status) in HEAT_STATUS:
            heat_rows.append(row)
            last=b
            continue
        if (case,status) in ARS_STATUS:
            ARS.result(next(spec for spec in ARS.CASES if spec[:2]==(case,status)),r,a,b)
            last=b
            continue
        need(r["status"]==status and type(r["luaCalls"]) is int and r["luaCalls"]==1 and r["inventoryUnchanged"] is True,
             "wrong_case")
        if i<3:
            k=r["observationTick"]
            need(type(k) is int and a<=k<=b and r["worldUnchanged"] is True,"wrong_case")
        if i<2:
            need(r["left"]==r["right"]=="blueprint_only","layout_receipt")
        elif i==2:
            need(r["connection"]=="connected" and r["nodeHint"]=="node_headroom" and type(r["channels"]) is int and r["channels"]==1
                 and r["reason"]=="local_cable_only" and r["nativeEdge"] is True and r["nativeController"]=="CONTROLLER_ONLINE","ae2_receipt")
        else:
            need(r["originalUnchanged"] is True and type(r["faces"]) is int and type(r["channels"]) is int
                 and (r["faces"],r["channels"])==((6,5) if i==3 else (0,0)),"mek_receipt")
        last=b
    HEAT.verify_results(heat_rows,revoked)

def main(game,run):
    need(re.fullmatch(r"[a-f0-9]{16}",run),"receipt")
    game=game.resolve(strict=True)
    log=game/"craftai-wave-private.jsonl"
    need(log.is_file() and not log.is_symlink() and log.stat().st_size<128*1024,"receipt")
    events=[json.loads(x,object_pairs_hook=strict) for x in log.read_text().splitlines()]
    need(all(type(e) is dict and set(e)=={"event","data"} for e in events) and tuple(e["event"] for e in events)==EVENTS,"receipt")
    world_name=f"craftai-wave-shared-{run}"
    launch,arm,last=events[0]["data"],events[1]["data"],events[-1]["data"]
    need(launch==dict(run=run,world=world_name,zero_model=True,loader="21.1.268",suite="workshop_268_readonly"),"same_world")
    owner,body=map(uuid.UUID,(arm["owner"],arm["body"]))
    need(owner!=body and last["owner"]==str(owner) and last["body"]==str(body)
         and last["zero_model"] is last["all_same_world"] is True and last["cases"]==len(CASES),"same_world")
    check_outcomes(events)
    saves=game/"saves";world=saves/world_name
    need(not saves.is_symlink() and world.is_dir() and not world.is_symlink()
          and [x.name for x in saves.iterdir() if x.is_dir()]==[world_name] and not_locked(world/"session.lock"),"native_lock")
    pd=world/"playerdata"
    need(pd.is_dir() and not pd.is_symlink(),"native_player")
    level,bot=nbt(world/"level.dat")["Data"],nbt(pd/f"{body}.dat")
    need(level["GameType"]==1 and not level["allowCommands"] and level["LevelName"]==world_name
         and bot["Dimension"]=="minecraft:overworld" and uuid.UUID(bytes=struct.pack(">4i",*bot["UUID"]))==body,"native_player")
    inv=bot["Inventory"];slots={}
    need(type(inv) is list and len(inv)<=41,"native_inventory")
    for row in inv:
        i=row["Slot"]
        if type(i) is int and 0<=i<36:
            item,count=row["id"],row["count"]
            need(i not in slots and KEY.fullmatch(item) and type(count) is int and count>0,"native_inventory")
            slots[i]=dict(slot=i,item=item,count=count)
    need(last["slots"]==[slots[i] for i in sorted(slots)],"native_inventory")

    a=anchor(last["layout_scene"],100,3)
    b=anchor(last["ae2_scene"],75,5)
    need(a[0]//16==b[0]//16 and a[2]//16==b[2]//16 and b[1]-a[1]==8,"native_decode")
    la=get_chunk(world,a[0]//16,a[2]//16)
    layout_scene(la,a);ae2_scene(la,b)

    mek=last["mek_scene"]
    need(type(mek) is list and len(mek)==1 and type(mek[0]) is dict
         and set(mek[0])=={"station","block","pos","native_config"}
         and mek[0]["station"]=="enrich" and mek[0]["block"]==MEK and mek[0]["native_config"]==STOCK,"mek_scene")
    pos=mek[0]["pos"]
    need(type(pos) is list and len(pos)==3 and all(type(t) is int and abs(t)<29_999_900 for t in pos) and pos[1]==a[1]-6,"mek_scene")
    x,y,z=pos
    need(abs(x-a[0])<=16 and abs(z-a[2])<=16,"same_world")
    mek_scene(get_chunk(world,x//16,z//16),tuple(pos))

    policy=world/"serverconfig/worksite-observer.json"
    need(policy.is_file() and not policy.is_symlink() and policy.stat().st_size<8192,"policy")
    heated=last["heat_scene"]
    # Triangulate the stage cells from the already validated original enrichment station position.
    quantum=(x+1,y,z-3)
    heater=(x-3,y,z-1)
    heat_sites=[dict(kind="station",block=block,**dict(zip("xyz",point,strict=True)))
                for block,point in ((HEAT.QUANTUM,quantum),(HEAT.HEATER,heater))]
    need(type(heated) is list and len(heated)==2 and [row["pos"] for row in heated]==[list(quantum),list(heater)],"mek_heat_saved_proof")
    ars_sites=ARS.close(world,last["ars_scene"],a,get_chunk,named_block)
    need(HEAT.strict_same(json.loads(policy.read_text(),object_pairs_hook=strict),dict(isolated_fixture=True,enabled=False,owner=str(owner),
        dimension="minecraft:overworld",companions=[str(body)],radius=10,
        sites=[dict(kind="station",block=MEK,x=x,y=y,z=z),*heat_sites,*ars_sites],layout_preview_plots=[])),"policy")
    HEAT.verify_native(world,heated,heat_sites,get_chunk,named_block,not_locked)
    need(not_locked(world/"session.lock"),"native_lock")
    print("PASS workshop_268_one_world_saved_rechecked_lock_released")
    for case,status in CASES:print("PASS",case,status)

if __name__=="__main__":
    try:main(Path(sys.argv[1]),sys.argv[2])
    except Exception as e:
        label=str(e) if type(e) is ValueError and str(e) in ERRORS else "native_decode"
        print("FAIL workshop_268_save_"+label,file=sys.stderr)
        raise SystemExit(1) from None
