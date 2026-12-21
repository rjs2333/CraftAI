"""Independent cases and Anvil attestation. Caller supplies the verified shared .268 read-only decoder."""
from types import MappingProxyType

QUANTUM="mekanism:quantum_entangloporter"
HEATER="mekanism:resistive_heater"
CASES=(
    ("mek_heat_quantum_unbound","observed",6,6,1,0),
    ("mek_heat_heater_unsupported","unsupported_machine",0,0,0,1),
    ("mek_heat_scope_denied","unavailable",0,0,0,0),
)
STOCK=MappingProxyType({**{f"config{i}":(4,1,1,1,1,1) for i in range(4)},
                       "config4":(7,7,7,7,7,7),**{f"eject{i}":0 for i in range(5)}})

def need(ok):
    if not ok: raise ValueError("mek_heat_saved_proof")

def strict_same(left,right):
    return (type(left) is type(right) and
        ((set(left)==set(right) and all(strict_same(left[k],right[k]) for k in left)) if type(left) is dict else
        (len(left)==len(right) and all(strict_same(a,b) for a,b in zip(left,right))) if type(left) is list else left==right))

def verify_results(verified,revoked_tick):
    need(type(verified) is list and len(verified)==3 and type(revoked_tick) is int)
    last=-1
    for i,((case,status,faces,heat,unbound,heater),row) in enumerate(zip(CASES,verified,strict=True)):
        now=row["verified_tick"]; armed=row["armed_tick"]
        need(type(now) is int and type(armed) is int and last<armed<now<armed+600 and row["case"]==case
             and row["denied"] is (i==2) and (now<revoked_tick if i<2 else armed>=revoked_tick))
        need(strict_same(row["result"],dict(caseId=case,status=status,luaCalls=1,faces=faces,heatRows=heat,nativeUnbound=unbound,
             nativeHeaterHasHeat=heater,matricesUnchanged=True)))
        last=now

def verify_native(world,rows,sites,get_chunk,named_block,not_locked):
    need(type(rows) is list and len(rows)==2 and type(sites) is list and len(sites)==2 and not_locked(world/"session.lock"))
    seen=set()
    stock={k:list(v) if type(v) is tuple else v for k,v in STOCK.items()}
    for row,expected in zip(rows,(QUANTUM,HEATER),strict=True):
        need(type(row) is dict and set(row)=={"pos","block","native_config"} and row["block"]==expected)
        pos=row["pos"]
        need(type(pos) is list and len(pos)==3 and all(type(n) is int and abs(n)<29_999_900 for n in pos)
             and -62<=pos[1]<=318 and tuple(pos) not in seen)
        x,y,z=pos;seen.add(tuple(pos))
        policy=dict(x=x,y=y,z=z,block=expected,kind="station")
        need(sum(strict_same(s,policy) for s in sites)==1)
        native=get_chunk(world,x//16,z//16)
        need(named_block(native,tuple(pos))==expected)
        tiles=native["block_entities"]
        need(type(tiles) is list and len(tiles)<=1024)
        found=[t for t in tiles if [t.get(key) for key in "xyz"]==pos]
        need(len(found)==1 and found[0].get("id")==expected)
        tile=found[0]
        expected_matrix=stock if expected==QUANTUM else {}
        need(strict_same(row["native_config"],expected_matrix) and strict_same(tile.get("component_config",{}),expected_matrix))
        if expected==QUANTUM:
            # A saved Security frequency is allowed; forbidding the Inventory binding is enough.
            bound=tile.get("component_frequency",{})
            need(type(bound) is dict and not any(key.lower()=="inventory" for key in bound))
            need(facing(native,pos)=="west")
    need(not_locked(world/"session.lock"))

def facing(native,pos):
    x,y,z=pos
    sections=[s["block_states"] for s in native["sections"] if s.get("Y")==y//16]
    need(len(sections)==1)
    block=sections[0]; palette=block["palette"]
    need(type(palette) is list and 1<=len(palette)<=4096)
    if len(palette)==1:
        need(not block.get("data"))
        which=0
    else:
        bits=max(4,(len(palette)-1).bit_length());density=64//bits
        data=block["data"]
        need(type(data) is list and len(data)==(4096+density-1)//density)
        at=((y&15)<<8)|((z&15)<<4)|(x&15)
        n=data[at//density]
        need(type(n) is int and -(1<<63)<=n<(1<<63))
        which=(n>>((at%density)*bits))&((1<<bits)-1)
        need(which<len(palette))
    return palette[which]["Properties"]["facing"]
