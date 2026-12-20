"""Private Anvil proof for original Mekanism machine side configurations."""
from pathlib import Path
import zlib
from read_native import nbt_data, not_locked

LIMIT=8*1024*1024
REQUIRED={
    "enrich":"mekanism:enrichment_chamber",
    "separator":"mekanism:electrolytic_separator",
    "solar":"mekanism:solar_neutron_activator",
    "tank":"mekanism:basic_fluid_tank",
}


# Exact pin .85, independent of the live receipt. Native order FRONT/LEFT/RIGHT/BACK/TOP/BOTTOM.
# Derived from upstream MekanismBlocks, AttachedSideConfig, RelativeSide and DataType at a00109e.
STOCK={
    "enrich":{"config0":[1,1,1,1,1,1],"eject0":0,"config3":[1,1,4,8,1,1],"eject3":0},
    "separator":{"config0":[1,1,1,1,1,1],"eject0":0,"config1":[1,1,1,1,1,1],"eject1":0,
                 "config2":[0,5,6,0,0,0],"eject2":1,"config3":[1,5,6,8,0,0],"eject3":0},
    "solar":{"config2":[4,1,1,1,0,1],"eject2":1,"config3":[1,1,4,1,0,1],"eject3":0},
    "tank":{},
}


def need(condition, code):
    if not condition:
        raise ValueError(code)


def load_chunk(world, cx, cz):
    path=world/"region"/f"r.{cx//32}.{cz//32}.mca"
    need(not path.parent.is_symlink() and path.is_file() and not path.is_symlink(),"mek_native_region_invalid")
    with path.open("rb") as stream:
        stream.seek(4*((cx%32)+32*(cz%32)))
        header=stream.read(4)
        need(len(header)==4,"mek_native_region_header")
        sector,span=int.from_bytes(header[:3],"big"),header[3]
        need(sector>=2 and span>0,"mek_native_region_location")
        stream.seek(4096*sector)
        size=stream.read(4)
        need(len(size)==4,"mek_native_chunk_header")
        length=int.from_bytes(size,"big")
        need(1<length<=4096*span-4 and stream.read(1)==b"\x02","mek_native_chunk_size")
        data=stream.read(length-1)
        need(len(data)==length-1,"mek_native_chunk_truncated")
    decoder=zlib.decompressobj()
    raw=decoder.decompress(data,LIMIT+1)
    need(decoder.eof and not decoder.unused_data and len(raw)<=LIMIT,"mek_native_chunk_compression")
    parsed=nbt_data(raw)
    need(parsed["xPos"]==cx and parsed["zPos"]==cz,"mek_native_chunk_identity")
    return parsed["block_entities"]


def verify_mek_regions(world, rows, policy_sites):
    need(type(rows) is list and len(rows)==4 and type(policy_sites) is list and len(policy_sites)==4
         and not_locked(world/"session.lock"),"mek_expected_stations_invalid")
    seen,positions,chunks=set(),set(),{}
    for row in rows:
        need(type(row) is dict and set(row)=={"station","block","pos","native_config"},"mek_saved_row_shape")
        key,pos,block,exp=row["station"],row["pos"],row["block"],row["native_config"]
        need(key in REQUIRED and key not in seen and block==REQUIRED[key] and type(pos) is list and len(pos)==3
             and all(type(n) is int and abs(n)<=30_000_000 for n in pos) and -2048<=pos[1]<=2047
             and tuple(pos) not in positions and type(exp) is dict,"mek_saved_row_identity")
        seen.add(key);positions.add(tuple(pos))
        x,y,z=pos
        need(policy_sites.count(dict(x=x,y=y,z=z,block=block,kind="station"))==1,"mek_saved_station_policy")
        cell=(x//16,z//16)
        if cell not in chunks:
            chunks[cell]=load_chunk(world,*cell)
        tile=[t for t in chunks[cell] if [t.get(k) for k in ("x","y","z")]==pos]
        need(len(tile)==1 and tile[0].get("id")==block,"mek_saved_tile_identity")
        native=tile[0].get("component_config",{})
        need(type(native) is dict,"mek_saved_config_type")
        if key=="tank":
            need(not exp and not native,"mek_tank_incorrectly_became_configurable")
            continue
        types={2,3} if key=="solar" else {0,3} if key=="enrich" else {0,1,2,3}
        expect_keys={prefix+str(n) for n in types for prefix in ("config","eject")}
        need(set(exp)==expect_keys and set(native)==expect_keys,"mek_saved_config_channels")
        for n in types:
            modes=exp["config"+str(n)]
            eject=exp["eject"+str(n)]
            need(type(modes) is list and len(modes)==6 and all(type(v) is int and 0<=v<=9 for v in modes)
                 and type(eject) is int and eject in (0,1),"mek_saved_config_encoding")
        need(native==exp,"mek_saved_config_disagrees")
        need(native==STOCK[key],"mek_saved_not_original_item_config")
    need(seen==set(REQUIRED) and not_locked(world/"session.lock"),"mek_final_world_lock")
