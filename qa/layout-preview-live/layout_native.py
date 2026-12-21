"""Private post-close Anvil/block-entity proof. No writes; never reports native positions."""
import zlib
from read_native import nbt_data, not_locked

LIMIT=8*1024*1024
AIR="minecraft:air"
STONE="minecraft:stone"
BLOCKER="minecraft:obsidian"
ORB="powah:energizing_orb"
PEDESTAL="ars_nouveau:arcane_pedestal"

def need(ok):
    if not ok:raise ValueError("layout_native_scene_changed")

def get_chunk(world,cx,cz):
    path=world/"region"/f"r.{cx//32}.{cz//32}.mca"
    need(path.is_file() and not path.is_symlink() and not path.parent.is_symlink())
    with path.open("rb") as stream:
        stream.seek(4*((cx%32)+32*(cz%32)))
        row=stream.read(4)
        need(len(row)==4)
        sector,span=int.from_bytes(row[:3],"big"),row[3]
        need(sector>=2 and span>0)
        stream.seek(4096*sector)
        n=stream.read(4)
        need(len(n)==4)
        length=int.from_bytes(n,"big")
        need(1<length<=span*4096-4 and stream.read(1)==b"\x02")
        data=stream.read(length-1)
        need(len(data)==length-1)
    decoder=zlib.decompressobj()
    unpacked=decoder.decompress(data,LIMIT+1)
    need(decoder.eof and not decoder.unused_data and not decoder.unconsumed_tail and len(unpacked)<=LIMIT)
    result=nbt_data(unpacked)
    need(result.get("xPos")==cx and result.get("zPos")==cz)
    return result

def named_block(chunk,point):
    x,y,z=point
    ys=y//16
    matching=[section for section in chunk["sections"] if section.get("Y")==ys]
    need(len(matching)<=1)
    if not matching or "block_states" not in matching[0]:return AIR
    state=matching[0]["block_states"]
    palette=state["palette"]
    need(type(palette) is list and 1<=len(palette)<=4096)
    if len(palette)==1:
        need("data" not in state or state["data"]==[])
        idx=0
    else:
        width=max(4,(len(palette)-1).bit_length())
        per=64//width
        i=((y%16)*16+(z%16))*16+x%16
        data=state["data"]
        need(len(data)==(4096+per-1)//per)
        idx=(data[i//per]>>((i%per)*width))&((1<<width)-1)
        need(idx<len(palette))
    block=palette[idx]["Name"]
    need(type(block) is str and 0<len(block)<=128)
    return block

def blocks_at(anchor):
    x,y,z=anchor
    p=lambda dx,dy,dz:(x+dx,y+dy,z+dz)
    powah={p(a,h,b):AIR for a in range(5) for h in range(-2,2) for b in (0,1)}
    ars={p(8+a,h,b):AIR for a in range(-2,3) for h in range(-1,2) for b in range(-1,3)}
    for a in range(5):powah[p(a,-1,1)]=STONE
    for a in (1,2,4):powah[p(a,-1,0)]=STONE
    for a in range(-2,3):
        for b in range(-1,3):
            if (a,b)!=(0,0):ars[p(8+a,-1,b)]=STONE
    powah[p(1,0,0)]=BLOCKER
    entities={p(4,0,0):ORB,p(7,0,1):PEDESTAL,p(9,0,1):PEDESTAL}
    return powah|ars|entities,entities

def confirm_blocks(chunk,anchor):
    states,tiles=blocks_at(anchor)
    need(len(states)==100)
    need(all(named_block(chunk,point)==want for point,want in states.items()))
    seen={}
    records=chunk["block_entities"]
    need(type(records) is list and len(records)<=1024)
    for entry in records:
        point=tuple(entry[k] for k in ("x","y","z"))
        if point in states:
            need(point not in seen)
            seen[point]=entry["id"]
    need(seen==tiles)

def verify_scene(world,scene,sites,plots):
    need(type(scene) is dict and set(scene)=={"anchor","scene_count"} and scene["scene_count"]==100)
    at=scene["anchor"]
    need(type(at) is list and len(at)==3 and all(type(i) is int for i in at))
    x,y,z=at
    need(x%16==3 and z%16==3 and -64<=y-2 and y+1<=319 and abs(x)<29_999_900 and abs(z)<29_999_900)
    states,tiles=blocks_at(at)
    need(all((a//16,b//16)==(x//16,z//16) for a,_,b in states))
    need(plots==[dict(profile="powah",x=x,y=y,z=z,shared_walkway=False),
                 dict(profile="ars",x=x+8,y=y,z=z,shared_walkway=True)])
    need(type(sites) is list and len(sites)==3 and
         all(sites.count(dict(kind="station",x=a,y=h,z=b,block=bid))==1 for (a,h,b),bid in tiles.items()))
    need(not_locked(world/"session.lock"))
    confirm_blocks(get_chunk(world,x//16,z//16),at)
    need(not_locked(world/"session.lock"))
