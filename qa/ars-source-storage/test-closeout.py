"""Synthetic independent Anvil and receipt controls; do not start Minecraft."""
from copy import deepcopy
from importlib import import_module
c=import_module("ars-source-closeout")
at=(7,50,7)
blocks,tiles,stored=c.structure(at)
chunk={"blocks":blocks, "block_entities":[dict(zip("xyz",p),id=k,source=stored.get(p,1_000_000)) for p,k in tiles.items()]}
def named(chunk,p):return chunk["blocks"].get(p)
layout=(3,34,3)
report=dict(anchor=list(at),scene_count=189,native_empty=0,native_partial=3000,native_clicks=3)
assert len(c.close(None,report,layout,lambda *_:chunk,named))==3
def reject(f,*a):
    try:f(*a)
    except (ValueError,KeyError):return
    raise AssertionError("broken native Source save accepted")
for i,bad in ((0,False),(0,1),(1,2999),(1,"3000")):
    wrong=deepcopy(chunk);wrong["block_entities"][i]["source"]=bad
    reject(c.scene,wrong,at,named)
wrong=deepcopy(chunk);del wrong["block_entities"][1]["source"];reject(c.scene,wrong,at,named)
wrong=deepcopy(chunk);wrong["block_entities"][2]["id"]=c.JAR;reject(c.scene,wrong,at,named)
wrong=deepcopy(chunk);wrong["block_entities"].append(wrong["block_entities"][0]);reject(c.scene,wrong,at,named)
reject(c.close,None,{**report,"native_clicks":True},layout,lambda *_:chunk,named)
reject(c.close,None,{**report,"anchor":[7,51,7]},layout,lambda *_:chunk,named)
for ix,(case,status,amount,cap) in enumerate(c.CASES):
    row=dict(caseId=case,status=status,storedSource=amount,capacitySource=cap,luaCalls=1,
             observationTick=52 if amount>=0 else -1,worldUnchanged=True,inventoryUnchanged=True)
    c.result(c.CASES[ix],row,51,53)
    for key,value in (("storedSource",False),("capacitySource",0),("observationTick",91),("worldUnchanged",False)):
        reject(c.result,c.CASES[ix],{**row,key:value},51,53)
print("PASS actual Source NBT field closeout logic: 1 synthetic valid / 9 damaged save negatives; 5 receipts / 20 corrupt receipt negatives")
