#!/usr/bin/env python3
"""Counts synthetic Anvil payloads only; no client, native save, or simulated production."""
from copy import deepcopy
from layout_native import AIR, BLOCKER, ORB, blocks_at, confirm_blocks, named_block

def material(anchor):
    cells,tiles=blocks_at(anchor)
    names=sorted(set(cells.values()))
    empty=[0]*256
    chunk={"sections":[],"block_entities":[dict(x=x,y=y,z=z,id=s) for (x,y,z),s in tiles.items()]}
    for s in sorted({y//16 for x,y,z in cells}):
        block_state={"palette":[{"Name":n} for n in names],"data":empty.copy()}
        for (x,y,z),want in cells.items():
            if y//16!=s:continue
            i=((y%16)*16+(z%16))*16+x%16
            block_state["data"][i//16]|=names.index(want)<<((i%16)*4)
        chunk["sections"].append(dict(Y=s,block_states=block_state))
    return chunk

def reject(f):
    try:f()
    except (ValueError,KeyError,IndexError):return
    raise AssertionError("native negative accepted")

def main():
    for anchor in [(19,65,35),(-13,-48,-13)]: # signed chunks, including an across-section sampled volume
        chunk=material(anchor)
        confirm_blocks(chunk,anchor)
        x,y,z=anchor
        assert named_block(chunk,(x+1,y,z))==BLOCKER
        assert named_block(chunk,(x+4,y,z))==ORB
        assert named_block(chunk,(x,y-2,z))==AIR
        n=deepcopy(chunk);n["block_entities"].clear()
        reject(lambda:confirm_blocks(n,anchor))
        n=deepcopy(chunk);n["block_entities"][0]["id"]="minecraft:chest"
        reject(lambda:confirm_blocks(n,anchor))
        n=deepcopy(chunk);n["block_entities"].append(dict(n["block_entities"][0]))
        reject(lambda:confirm_blocks(n,anchor))
        n=deepcopy(chunk);n["sections"][0]["block_states"]["data"].pop()
        reject(lambda:confirm_blocks(n,anchor))
        n=deepcopy(chunk)
        s=next(s for s in n["sections"] if s["Y"]==y//16)["block_states"]
        i=((y%16)*16+(z%16))*16+(x+1)%16
        s["data"][i//16]&=~(15<<((i%16)*4)) # remove the obstruction; index 0 is air
        reject(lambda:confirm_blocks(n,anchor))
    print("PASS synthetic block palette and entity guards (2 positives, 10 negatives); no native world")
if __name__=="__main__": main()
