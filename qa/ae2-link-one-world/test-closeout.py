#!/usr/bin/env python3
from copy import deepcopy
from ae2_native import BUS,DRIVE,check_chunk,geometry

def encode(at):
    scene,expected=geometry(at)
    palette=sorted(set(scene.values()))
    tags=[]
    for s in sorted({y//16 for x,y,z in scene}):
        data=[0]*256
        for (x,y,z),block in scene.items():
            if y//16==s:
                bit=((y%16)*16+(z%16))*16+x%16
                data[bit//16]|=palette.index(block)<<((bit%16)*4)
        tags.append(dict(Y=s,block_states=dict(palette=[{"Name":b} for b in palette],data=data)))
    tiles=[]
    for (x,y,z),tile in expected.items():
        row=dict(x=x,y=y,z=z,id=tile)
        if tile==BUS:row["cable"]={"id":"ae2:blue_smart_cable"}
        if tile==DRIVE:row["inv"]={f"item{i}":{} for i in range(10)}
        tiles.append(row)
    return dict(sections=tags,block_entities=tiles)

def reject(chunk,at):
    try:check_chunk(chunk,at)
    except (ValueError,KeyError,IndexError):return
    raise AssertionError("invalid scene accepted")

for at in [(21,64,21),(-11,-48,-11)]:
    original=encode(at)
    check_chunk(original,at)
    bad=deepcopy(original); bad["block_entities"][0]["cable"]["id"]="ae2:red_smart_cable"; reject(bad,at)
    bad=deepcopy(original); bad["block_entities"][0]["east"]={"id":"ae2:pattern_provider"}; reject(bad,at)
    bad=deepcopy(original); bad["block_entities"].pop(); reject(bad,at)
    bad=deepcopy(original); bad["block_entities"].append(bad["block_entities"][0]); reject(bad,at)
    bad=deepcopy(original); bad["sections"][0]["block_states"]["data"].pop(); reject(bad,at)
    bad=deepcopy(original); drive=next(x for x in bad["block_entities"] if x["id"]==DRIVE); drive["inv"]["item0"]={"id":"minecraft:stone","count":1}; reject(bad,at)
    bad=deepcopy(original); drive=next(x for x in bad["block_entities"] if x["id"]==DRIVE); del drive["inv"]["item9"]; reject(bad,at)
print("PASS AE2 synthetic saved-scene proof: 2 positive / 14 negative; these are not true game saves")
