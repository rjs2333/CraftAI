"""Independent Anvil checks for the new Source Jar scene. No launched game or writes."""
JAR="ars_nouveau:source_jar"
CREATIVE="ars_nouveau:creative_source_jar"
CASES=(
    ("ars_source_empty","observed",0,10000),
    ("ars_source_partial","observed",3000,10000),
    ("ars_source_obscured","unknown",-1,-1),
    ("ars_source_creative","unsupported_container",-1,-1),
    ("ars_source_revoked","unavailable",-1,-1),
)
LABEL="ars_source_saved_proof"

def need(ok):
    if not ok:raise ValueError(LABEL)

def structure(at):
    need(type(at) is tuple and len(at)==3 and all(type(x) is int for x in at))
    x,y,z=at
    need(x%16==z%16==7 and -60<y<318)
    empty=(x-3,y,z);part=(x,y,z);creative=(x+3,y,z)
    tiles={empty:JAR,part:JAR,creative:CREATIVE}
    wanted={(x+dx,y+dy,z+dz):"minecraft:stone" if dy==-1 or dx==0 and dz==3 else "minecraft:air"
            for dx in range(-4,5) for dy in range(-1,2) for dz in range(-1,6)}
    return wanted|tiles,tiles,{empty:0,part:3000}

def sites(at):
    _,tiles,_=structure(at)
    return [dict(kind="station",block=kind,**dict(zip("xyz",point,strict=True))) for point,kind in tiles.items()]

def scene(chunk,at,named_block):
    blocks,tiles,stored=structure(at)
    need(len(blocks)==189 and all(named_block(chunk,p)==b for p,b in blocks.items()))
    got={}
    raw=chunk["block_entities"]
    need(type(raw) is list and len(raw)<=1024)
    for row in raw:
        p=tuple(row[k] for k in "xyz")
        if p not in blocks:continue
        need(all(type(x) is int for x in p) and p not in got and p in tiles and row["id"]==tiles[p])
        got[p]=row
    need(got.keys()==tiles.keys())
    for p,amount in stored.items():
        # Actual independent numeric Source NBT, never the Jar block's visual fill level.
        value=got[p].get("source")
        need(type(value) is int and value==amount)

def close(world,report,layout,get_chunk,named_block):
    need(type(report) is dict and set(report)=={"anchor","scene_count","native_empty","native_partial","native_clicks"})
    a=report["anchor"]
    need(type(a) is list and len(a)==3 and all(type(x) is int and abs(x)<29999900 for x in a))
    x,y,z=a
    need(x//16==layout[0]//16 and z//16==layout[2]//16 and y==layout[1]+16)
    expect={"scene_count":189,"native_empty":0,"native_partial":3000,"native_clicks":3}
    need(all(type(report[k]) is int and report[k]==v for k,v in expect.items()))
    at=tuple(a)
    scene(get_chunk(world,x//16,z//16),at,named_block)
    return sites(at)

def result(spec,r,a,b):
    case,status,store,cap=spec
    need(type(r) is dict and set(r)=={"caseId","status","luaCalls","storedSource","capacitySource","observationTick",
            "worldUnchanged","inventoryUnchanged"})
    need(r["caseId"]==case and r["status"]==status and type(r["luaCalls"]) is int and r["luaCalls"]==1
            and r["worldUnchanged"] is True and r["inventoryUnchanged"] is True)
    need(type(r["storedSource"]) is int and r["storedSource"]==store
            and type(r["capacitySource"]) is int and r["capacitySource"]==cap)
    tick=r["observationTick"]
    need(type(tick) is int and (a<=tick<=b if store>=0 else tick==-1))
