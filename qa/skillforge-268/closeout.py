#!/usr/bin/env python3
"""Strict independent closeout for SkillForge's four receipts and two native fixture cells."""
import re

ORB="powah:energizing_orb"
FURNACE="minecraft:furnace"
CASES=(("skillforge_orb_identified","seen_authorized"),("skillforge_powah_recipe","generated_live_recipe"),
       ("skillforge_furnace_unsupported","need_native_capability"),("skillforge_revoked","withheld"))
IDS=frozenset(k for k,_ in CASES)

def need(ok, reason):
    if not ok: raise ValueError(reason)

def exact(a,b):
    if type(a) is not type(b):return False
    if isinstance(a,dict):return a.keys()==b.keys() and all(exact(a[k],b[k]) for k in a)
    if isinstance(a,list):return len(a)==len(b) and all(exact(x,y) for x,y in zip(a,b))
    return a==b

def verify_results(rows,revoked):
    need(type(rows) is list and len(rows)==4 and type(revoked) is int,"forge_receipt_count")
    previous=-1
    for i,(row,(case,status)) in enumerate(zip(rows,CASES,strict=True)):
        need(type(row) is dict and set(row)=={"result","case","armed_tick","verified_tick","denied"},"forge_receipt_shape")
        a,b=row["armed_tick"],row["verified_tick"]
        denied=i==3
        need(type(a) is int and type(b) is int and previous<a<=b<a+600 and row["case"]==case
             and row["denied"] is denied and (a>=revoked if denied else b<revoked),"forge_receipt_order")
        r=row["result"]
        t=r["observationTick"]
        need(type(t) is int and (t==-1 if denied else a<=t<=b),"forge_observation_tick")
        need(exact(r,dict(caseId=case,status=status,luaCalls=1,nativeReads=0 if denied else 1,authChecks=2,
                    authorizedBefore=not denied,authorizedAfter=not denied,scopeStable=True,fixtureUnchanged=True,
                    generatedCandidate=i==1,modelUsed=False,nativeApi="workshop.powah.orb" if i%2 else "numen.scan.block",
                    observationTick=t)),"forge_receipt_mismatch")
        previous=b

def floor_sites(scene,layout):
    need(type(scene) is dict and set(scene)=={"orb","furnace","held","stillUnpowered"} and
         exact(scene["held"],2) and scene["stillUnpowered"] is True,"forge_scene_shape")
    cx,cz=layout[0]//16,layout[2]//16;y=layout[1]+24
    orb,oven=(cx*16+9,y,cz*16+6),(cx*16+11,y,cz*16+8)
    need(exact(scene["orb"],list(orb)) and exact(scene["furnace"],list(oven)),"forge_scene_location")
    return orb,oven

def last_policy_sites(scene,layout):
    o,f=floor_sites(scene,layout)
    return [dict(kind="station",block=block,**dict(zip("xyz",at,strict=True))) for at,block in ((o,ORB),(f,FURNACE))]

def verify_native(world,scene,layout,get_chunk,named_block):
    orb,furnace=floor_sites(scene,layout)
    x,y,z=orb
    chunk=get_chunk(world,x//16,z//16)
    for dx in range(-2,3):
        for dz in range(0,5):
            need(named_block(chunk,(x+dx,y-1,z+dz))=="minecraft:stone","forge_platform_saved")
    need(named_block(chunk,orb)==ORB and named_block(chunk,furnace)==FURNACE,"forge_native_block")
    entries=chunk["block_entities"]
    need(type(entries) is list and len(entries)<=1024,"forge_native_entities")
    relevant={}
    for e in entries:
        p=tuple(e[k] for k in ("x","y","z"))
        if p not in (orb,furnace):continue
        need(p not in relevant,"forge_native_duplicate")
        relevant[p]=e
    need(set(relevant)=={orb,furnace},"forge_native_tiles")
    a,b=relevant[orb],relevant[furnace]
    need(a.get("id")==ORB and exact(a.get("Size"),7) and a.get("contain_recipe")==1 and
         exact(a.get("energy_stored_buffer"),0) and type(a.get("energy_capacity_buffer")) is int
         and 0<a["energy_capacity_buffer"]<9_007_199_254_740_992,"forge_native_orb_metadata")
    need(exact(a.get("Items"),[{"Slot":1,"id":"minecraft:iron_ingot","count":1},
                               {"Slot":2,"id":"minecraft:gold_ingot","count":1}]),"forge_native_orb_slots")
    need(b.get("id")==FURNACE and exact(b.get("Items",[]),[]) and b.get("BurnTime",0)==0,"forge_native_furnace_dirty")
