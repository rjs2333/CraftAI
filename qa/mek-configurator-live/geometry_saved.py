"""Independently inspect the saved separation and local room blocks. No game paths/output here."""
import math
import struct
import uuid
from read_native import nbt


def need(ok, fixed):
    if not ok: raise ValueError(fixed)


def actor_cell(row, identity, centered=False):
    need(type(row) is dict and row.get("Dimension")=="minecraft:overworld"
         and uuid.UUID(bytes=struct.pack(">4i",*row["UUID"]))==identity,"cfg_saved_actor_identity")
    pos=row["Pos"]
    need(type(pos) is list and len(pos)==3 and all(type(n) is float and math.isfinite(n)
              and abs(n)<=30_000_000 for n in pos),"cfg_saved_actor_position")
    x,y,z=(math.floor(n) for n in pos)
    need(not centered or (abs(pos[0]-x-0.5)<0.30 and abs(pos[2]-z-0.5)<0.30 and 0<=pos[1]-y<0.30),"cfg_saved_actor_not_centered")
    return x,y,z


def block_name(chunk,x,y,z):
    matches=[section for section in chunk["sections"] if section["Y"]==y//16]
    need(len(matches)==1 and type(matches[0].get("block_states")) is dict,"cfg_saved_section_missing")
    storage=matches[0]["block_states"]
    palette=storage["palette"]
    need(type(palette) is list and 1<=len(palette)<=4096,"cfg_saved_palette_invalid")
    data=storage.get("data",[])
    if len(palette)==1:
        need(not data,"cfg_saved_singleton_palette")
        idx=0
    else:
        bits=max(4,(len(palette)-1).bit_length())
        density=64//bits
        coordinate=((y&15)<<8)|((z&15)<<4)|(x&15)
        need(type(data) is list and len(data)==(4096+density-1)//density,"cfg_saved_palette_encoding")
        packed=data[coordinate//density]
        need(type(packed) is int and -(1<<63)<=packed<(1<<63),"cfg_saved_palette_long")
        idx=(packed>>((coordinate%density)*bits))&((1<<bits)-1)
        need(idx<len(palette),"cfg_saved_palette_index")
    name=palette[idx]["Name"]
    need(type(name) is str,"cfg_saved_block_name")
    return name


def verify_geometry(world,rows,companion,owner,pd,level,body_id,load_chunk):
    x,y,z=rows[0]["pos"]
    actor=actor_cell(companion,body_id,True)
    native_file=pd/(str(owner)+".dat")
    if native_file.exists() or native_file.is_symlink():
        host=actor_cell(nbt(native_file),owner)
        # If integrated level.dat also records this player, cross-check it rather than using it to hide a mismatch.
        if "Player" in level:
            need(actor_cell(level["Player"],owner)==host,"cfg_saved_owner_positions_disagree")
    else:
        host=actor_cell(level["Player"],owner)
    need(actor==(x,y,z-1) and host==(x,y,z-2) and actor!=host,"cfg_saved_actor_separation_wrong")

    cache={}
    def block(at):
        ax,ay,az=at
        ck=(ax//16,az//16)
        if ck not in cache: cache[ck]=load_chunk(world,*ck)
        return block_name(cache[ck],ax,ay,az)
    need(block((x,y+1,z))=="minecraft:stone","cfg_saved_roof_wrong")
    need(block((x,y,z))=="mekanism:enrichment_chamber","cfg_saved_base_block_wrong")
    floors={"minecraft:grass_block","minecraft:dirt","minecraft:stone"}
    for ax,ay,az in (actor,host,(x,y,z)):
        need(block((ax,ay-1,az)) in floors,"cfg_saved_floor_wrong")
    for ax,ay,az in (actor,host):
        need(block((ax,ay,az))=="minecraft:air" and block((ax,ay+1,az))=="minecraft:air","cfg_saved_stance_obstructed")
