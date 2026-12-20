"""Post-close proof of the exact final three-cable ad-hoc fixture. Never traverses a saved AE grid."""
from layout_native import get_chunk, named_block, not_locked

AIR="minecraft:air"
STONE="minecraft:stone"
BUS="ae2:cable_bus"
POWER="ae2:creative_energy_cell"
DRIVE="ae2:drive"
BLUE="ae2:blue_smart_cable"

def require(ok):
    if not ok:raise ValueError("ae2_native_scene_invalid")

def geometry(at):
    x,y,z=at
    scene={(x+dx,y+dy,z+dz):STONE if dy==-1 else AIR for dx in range(-2,3) for dy in range(-1,2) for dz in range(-2,3)}
    tiles={(x+dx,y,z):BUS for dx in (-1,0,1)}
    tiles[(x-2,y,z)]=POWER
    tiles[(x+2,y,z)]=DRIVE
    return scene|tiles,tiles

def check_chunk(chunk,at):
    scene,tiles=geometry(at)
    require(len(scene)==75 and all(named_block(chunk,p)==block for p,block in scene.items()))
    seen={}
    parts=chunk["block_entities"]
    require(type(parts) is list and len(parts)<=1024)
    for tile in parts:
        p=(tile["x"],tile["y"],tile["z"])
        if p not in scene:continue
        require(p not in seen and p in tiles and tiles[p]==tile["id"])
        seen[p]=tile["id"]
        if tile["id"]==BUS:
            require(tile["cable"]["id"]==BLUE)
            require(all(side not in tile for side in ("east","west","up","down","north","south")))
        if tile["id"]==DRIVE:
            # Pinned AEBaseInvBlockEntity writes all ten slots with ItemStack.saveOptional.
            require(tile["inv"]=={f"item{i}":{} for i in range(10)})
    require(seen==tiles)

def verify_ae2(world,saved,sites,plots):
    require(type(saved) is dict and set(saved)=={"anchor","scene_count"} and saved["scene_count"]==75)
    at=saved["anchor"]
    require(type(at) is list and len(at)==3 and all(type(n) is int for n in at))
    x,y,z=at
    require(x%16==5 and z%16==5 and abs(x)<29_999_900 and abs(z)<29_999_900 and -63<=y<=318)
    require(sites==[dict(kind="station",block=BUS,x=x,y=y,z=z)])
    require(plots==[dict(profile="ae2",x=x,y=y,z=z,ae2_faces=[])])
    require(not_locked(world/"session.lock"))
    check_chunk(get_chunk(world,x//16,z//16),at)
    require(not_locked(world/"session.lock"))
