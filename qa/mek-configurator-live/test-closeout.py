#!/usr/bin/env python3
"""Synthetic byte-level Anvil/companion NBT and revoked receipt controls; no game runs."""
import sys
from pathlib import Path

base=Path(__file__).resolve().parent.parent/"mek-sides-live"/"test-closeout.py"
source=base.read_text().replace('"minecraft:book"','"mekanism:configurator"')
source=source.replace('with tempfile.TemporaryDirectory() as temp:', r'''def geometry_region(world, rows, wrong_roof=False, obstructed=False):
    fixture["write_region"](world,rows)
    x,y,z=rows[0]["pos"]
    path=world/"region/r.0.0.mca"
    image=path.read_bytes()
    length=int.from_bytes(image[8192:8196],"big")
    previous=zlib.decompress(image[8197:8196+length])
    assert previous[-1:]==b"\0"
    blocks={
      (x,y,z):"mekanism:enrichment_chamber",(x,y+1,z):"minecraft:dirt" if wrong_roof else "minecraft:stone",
      **{(x,y-1,z-k):"minecraft:grass_block" for k in (0,1,2)}
    }
    if obstructed: blocks[x,y+1,z-1]="minecraft:stone"
    names=["minecraft:air","minecraft:stone","minecraft:grass_block","mekanism:enrichment_chamber","minecraft:dirt"]
    sections=[]
    for section in sorted({ay//16 for _,ay,_ in blocks}):
        values=[0]*256
        for (ax,ay,az),name in blocks.items():
            if ay//16!=section: continue
            slot=((ay&15)<<8)|((az&15)<<4)|(ax&15)
            values[slot//16] |= names.index(name) << ((slot%16)*4)
        palette=b"\x0a"+struct.pack(">i",len(names))+b"".join(compound(elem(8,"Name",text(n))) for n in names)
        data=struct.pack(">i",len(values))+b"".join(struct.pack(">Q",n) for n in values)
        sections.append(compound(elem(1,"Y",struct.pack(">b",section)),
                        elem(10,"block_states",compound(elem(9,"palette",palette),elem(12,"data",data)))))
    payload=zlib.compress(previous[:-1]+elem(9,"sections",b"\x0a"+struct.pack(">i",len(sections))+b"".join(sections))+b"\0")
    record=struct.pack(">i",len(payload)+1)+b"\x02"+payload
    assert len(record)<4096
    path.write_bytes(image[:8192]+record+bytes(4096-len(record)))

def actor_write(path,identity,x,y,z,tool=False):
    rows=[elem(8,"Dimension",text("minecraft:overworld")),
          elem(11,"UUID",struct.pack(">i",4)+identity.bytes),
          elem(9,"Pos",b"\x06"+struct.pack(">i3d",3,x,y,z))]
    if tool:
        rows.append(elem(9,"Inventory",b"\x0a"+struct.pack(">i",1)+compound(elem(1,"Slot",b"\2"),
                         elem(8,"id",text("mekanism:configurator")),elem(3,"count",struct.pack(">i",1)))))
    write(path,*rows)

with tempfile.TemporaryDirectory() as temp:''')
world_start=source.index('    write(pd/(str(body)+".dat")')
world_end=source.index('    (world/"region").mkdir()',world_start)
source=source[:world_start]+'''    actor_write(pd/(str(body)+".dat"),body,1.5,-60.0,3.5,True)
    actor_write(pd/(str(owner)+".dat"),owner,1.5,-60.0,2.5)
'''+source[world_end:]
source=source.replace('    fixture["write_region"](world,rows)\n    final_policy','    geometry_region(world,rows)\n    final_policy')
source=source.replace("x,y,z=1+offset,64,4","x,y,z=1+offset,-60,4")
source=source.replace('enumerate(fixture["REQ"].items())','enumerate([("enrich",fixture["REQ"]["enrich"])])')
source=source.replace('for i,(case,status,signature) in enumerate(v.CASES):','for i,(case,status) in enumerate(v.CASES):')
start=source.index('        keys=("faces","channels")')
end=source.index('        records.append(dict(event="verified"',start)
source=source[:start]+'''        r=(
           dict(status=status,luaReads=2,luaUses=1,nativeClicks=1,actualCompanion=True,before="output",
                observedAfter="input_output",otherFiveUnchanged=True,otherChannelsUnchanged=True)
           if i==0 else dict(status=status,luaReads=2,luaUses=1,nativeClicks=0,mainDenied=1,emptyOffhandDenied=1,nativeDenied=True,unchanged=True)
        )
'''+source[end:]
source=source.replace('PASS mek_sides_denied unavailable','PASS cfg_revoked revoked_no_change')
source=source.replace('reject("wrong_case_policy_epoch")','reject("wrong_event_sequence")')
start=source.index('    result=cli()\n    assert result.returncode==0')
source=source[:start]+'''    for tag,bad in (("nativeDenied",False),("nativeClicks",1),("unchanged",False),("mainDenied",2),("emptyOffhandDenied",0),("emptyOffhandDenied",2)):
        negative=records[-2]["data"]["result"]
        prev=negative[tag];negative[tag]=bad;write_records()
        reject("wrong_revocation_result")
        reject_cli()
        negative[tag]=prev;write_records()
    primary=records[2]["data"]["result"]
    for tag,bad in (("luaReads",1),("nativeClicks",2),("otherFiveUnchanged",False),("observedAfter","output")):
        prev=primary[tag];primary[tag]=bad;write_records()
        reject("wrong_positive_result")
        reject_cli()
        primary[tag]=prev;write_records()
    for channel,mutation in (("config3",[1,1,4,8,1,1]),("config0",[1,0,1,1,1,1]),("config3",[0,1,7,8,1,1]),("eject3",1)):
        wrong=deepcopy(rows);wrong[0]["native_config"][channel]=mutation
        geometry_region(world,wrong)
        reject("mek_saved_config_disagrees")
        reject_cli()
        records[-1]["data"]["native_sites"]=wrong;write_records()
        reject("mek_saved_not_original_item_config")
        reject_cli()
        records[-1]["data"]["native_sites"]=rows;write_records()
    geometry_region(world,rows,wrong_roof=True)
    reject("cfg_saved_roof_wrong")
    reject_cli()
    geometry_region(world,rows,obstructed=True)
    reject("cfg_saved_stance_obstructed")
    reject_cli()
    geometry_region(world,rows)
    actor_write(pd/(str(owner)+".dat"),owner,1.5,-60.0,3.5)
    reject("cfg_saved_actor_separation_wrong")
    reject_cli()
    actor_write(pd/(str(owner)+".dat"),owner,1.5,-60.0,2.5)
    actor_write(pd/(str(body)+".dat"),body,1.5,-60.0,2.5,True)
    reject("cfg_saved_actor_separation_wrong")
    reject_cli()
    actor_write(pd/(str(body)+".dat"),body,1.5,-60.0,3.5,True)
'''+source[start:]
exec(compile(source,str(base),"exec"),{"__file__":str(base),"__name__":"__main__"})
print("PASS same scope epochs and exactly one saved ITEM.RIGHT change; alternate face/channel/eject, lying revocation, wrong saved roof and overlapping/obstructed stance rejected")
