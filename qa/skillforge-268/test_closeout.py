#!/usr/bin/env python3
from copy import deepcopy
import closeout as c

def rows():
    return [dict(case=k,armed_tick=10+i*10,verified_tick=11+i*10,denied=i==3,
                  result=dict(caseId=k,status=s,luaCalls=1,nativeReads=0 if i==3 else 1,authChecks=2,
                             authorizedBefore=i!=3,authorizedAfter=i!=3,scopeStable=True,fixtureUnchanged=True,
                             generatedCandidate=i==1,modelUsed=False,nativeApi="workshop.powah.orb" if i%2 else "numen.scan.block",
                             observationTick=-1 if i==3 else 10+i*10))
                            for i,(k,s) in enumerate(c.CASES)]
def reject(label,func):
    try:func()
    except ValueError as got:assert str(got)==label
    else:raise AssertionError(label)

c.verify_results(rows(),35)
for i,field,value,e in [(3,"nativeReads",1,"forge_receipt_mismatch"),(1,"generatedCandidate",False,"forge_receipt_mismatch"),
                         (1,"generatedCandidate",1,"forge_receipt_mismatch"),(1,"authorizedAfter",False,"forge_receipt_mismatch"),
                         (2,"modelUsed",True,"forge_receipt_mismatch"),(0,"observationTick",1,"forge_observation_tick")]:
    altered=rows();altered[i]["result"][field]=value;reject(e,lambda:c.verify_results(altered,35))
reject("forge_receipt_order",lambda:c.verify_results(rows()[::-1],35))
reject("forge_receipt_order",lambda:c.verify_results(rows(),42))
layout=[3,68,3];scene=dict(orb=[9,92,6],furnace=[11,92,8],held=2,stillUnpowered=True)
a={"x":9,"y":92,"z":6,"id":c.ORB,"Size":7,"contain_recipe":1,"energy_stored_buffer":0,"energy_capacity_buffer":10_000,
    "Items":[{"Slot":1,"id":"minecraft:iron_ingot","count":1},{"Slot":2,"id":"minecraft:gold_ingot","count":1}]}
b={"x":11,"y":92,"z":8,"id":c.FURNACE,"Items":[],"BurnTime":0}
blocks={(9,92,6):c.ORB,(11,92,8):c.FURNACE}
blocks.update({(9+x,91,6+z):"minecraft:stone" for x in range(-2,3) for z in range(5)})
fixture={"block_entities":[a,b],"blocks":blocks}
def verify(data):
    c.verify_native(object(),scene,layout,lambda _w,x,z:data,lambda chunk,pt:chunk["blocks"].get(pt,"unknown"))
verify(fixture)
for field,value,e in [("energy_stored_buffer",2,"forge_native_orb_metadata"),("Items",[],"forge_native_orb_slots")]:
    altered=deepcopy(fixture);altered["block_entities"][0][field]=value;reject(e,lambda:verify(altered))
altered=deepcopy(fixture);altered["block_entities"][1]["BurnTime"]=5;reject("forge_native_furnace_dirty",lambda:verify(altered))
altered=deepcopy(fixture);altered["blocks"][(11,92,8)]="minecraft:air";reject("forge_native_block",lambda:verify(altered))
assert c.last_policy_sites(scene,layout)==[dict(kind="station",block=c.ORB,x=9,y=92,z=6),dict(kind="station",block=c.FURNACE,x=11,y=92,z=8)]
print("PASS closeout positive and 12 counterchecks; generated/model, scope and native save shapes only")
