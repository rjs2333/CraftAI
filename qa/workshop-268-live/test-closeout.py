#!/usr/bin/env python3
from copy import deepcopy
from importlib import import_module
from layout_native import blocks_at

v=import_module("verify-shared")
def encode(scene,tiles,pt,palette_meta=None):
    palette=sorted(set(scene.values()))
    out=[]
    for ysec in sorted({y//16 for x,y,z in scene}):
        words=[0]*256
        for (x,y,z),block in scene.items():
            if y//16==ysec:
                i=((y%16)*16+z%16)*16+x%16
                words[i//16]|=palette.index(block)<<((i%16)*4)
        tags=[{"Name":name} for name in palette]
        if palette_meta:
            for row in tags:
                if row["Name"] in palette_meta:row["Properties"]=palette_meta[row["Name"]]
        out.append(dict(Y=ysec,block_states=dict(palette=tags,data=words) if len(tags)>1 else dict(palette=tags)))
    te=[]
    for (x,y,z),tile in tiles.items():
        row=dict(x=x,y=y,z=z,id=tile)
        if tile==v.BUS:row["cable"]={"id":v.BLUE}
        if tile==v.DRIVE:row["inv"]={f"item{i}":{} for i in range(10)}
        if tile==v.MEK:row["component_config"]=deepcopy(v.STOCK)
        te.append(row)
    return dict(sections=out,block_entities=te)

def reject(check,data,p):
    try:check(data,p)
    except (ValueError,KeyError):return
    raise AssertionError("invalid saved fixture accepted")

at=(3,45,3)
scene,tiles=blocks_at(at)
scene[(4,45,3)]="minecraft:air"
p=encode(scene,tiles,at)
v.layout_scene(p,at)
bad=deepcopy(p);bad["block_entities"].pop();reject(v.layout_scene,bad,at)
at=(5,53,5)
scene,tiles=v.ae2_geometry(at)
p=encode(scene,tiles,at)
v.ae2_scene(p,at)
bad=deepcopy(p);next(x for x in bad["block_entities"] if x["id"]==v.BUS)["cable"]["id"]="ae2:red_smart_cable";reject(v.ae2_scene,bad,at)
bad=deepcopy(p);next(x for x in bad["block_entities"] if x["id"]==v.DRIVE)["inv"]["item0"]={"id":"minecraft:stone"};reject(v.ae2_scene,bad,at)
at=(4,39,6)
p=encode({at:v.MEK},{at:v.MEK},at,{v.MEK:dict(facing="east")})
v.mek_scene(p,at)
bad=deepcopy(p);bad["block_entities"][0]["component_config"]["config3"][1]=0;reject(v.mek_scene,bad,at)
bad=deepcopy(p);bad["sections"][0]["block_states"]["palette"][0]["Properties"]["facing"]="south";reject(v.mek_scene,bad,at)
print("PASS workshop .268 synthetic closeout: 3 intact / 5 corrupted native scene controls; no world boot")

# Integrated eight-case ordering, old receipts plus both genuine negative roles.
events=[]
for i,(case,status) in enumerate(v.CASES):
    t=i*10+10
    if i==v.AUTHORIZED:events.append(dict(event="revoked",data={"tick":t}))
    if (case,status) in v.HEAT_STATUS:
        spec=next(q for q in v.HEAT.CASES if q[0]==case)
        r=dict(caseId=case,status=status,luaCalls=1,faces=spec[2],heatRows=spec[3],nativeUnbound=spec[4],
               nativeHeaterHasHeat=spec[5],matricesUnchanged=True)
    else:
        r=dict(caseId=case,status=status,luaCalls=1,inventoryUnchanged=True)
        if i<2:r.update(left="blueprint_only",right="blueprint_only",observationTick=t,worldUnchanged=True)
        elif i==2:r.update(connection="connected",nodeHint="node_headroom",channels=1,reason="local_cable_only",
                           nativeEdge=True,nativeController="CONTROLLER_ONLINE",observationTick=t,worldUnchanged=True)
        else:r.update(originalUnchanged=True,faces=6 if i==3 else 0,channels=5 if i==3 else 0)
    events.append(dict(event="verified",data=dict(case=case,result=r,armed_tick=t,verified_tick=t+1,denied=i>=v.AUTHORIZED)))
v.check_outcomes(events)
for i,key,invalid in ((0,"worldUnchanged",False),(2,"nativeEdge",False),(3,"faces",0),(4,"nativeUnbound",True),
                       (5,"nativeHeaterHasHeat",0),(7,"faces",6),(8,"heatRows",1)):
    changed=deepcopy(events);changed[i]["data"]["result"][key]=invalid
    try:v.check_outcomes(changed)
    except (ValueError,KeyError): pass
    else:raise AssertionError("integrated receipt check accepted a corrupt case")
changed=deepcopy(events);changed[5],changed[7]=changed[7],changed[5]
try:v.check_outcomes(changed)
except ValueError:pass
else:raise AssertionError("integrated receipt check accepted denial before revocation")
print("PASS combined eight-case order: old five intact, one revocation, HEAT proof not interchangeable with old receipts")
