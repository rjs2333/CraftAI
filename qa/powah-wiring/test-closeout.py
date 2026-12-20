#!/usr/bin/env python3
"""Synthetic Anvil analogs, independent verifier exercised without Minecraft launch."""
from contextlib import redirect_stdout
import copy
import gzip
import io
import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zlib
import verify as v

def text(s):
    x=s.encode()
    return struct.pack(">H",len(x))+x
def elem(t,k,x):
    return bytes([t])+text(k)+x
def int_field(k,n): return elem(3,k,struct.pack(">i",n))
def byte(k,n): return elem(1,k,struct.pack(">b",n))
def field(k,s): return elem(8,k,text(s))
def body(*parts): return b"".join(parts)+b"\x00"
def pack_nbt(*parts): return b"\x0a\x00\x00"+body(*parts)
def list_tag(k,t,values): return elem(9,k,bytes([t])+struct.pack(">i",len(values))+b"".join(values))

def chunk_bytes(cx,cz,blocks,barrels):
    sections={}
    for xyz, names in blocks.items():
        x,y,z=xyz
        if (x//16,z//16)!=(cx,cz): continue
        sections.setdefault(y//16,{})[(x%16,y%16,z%16)]=names
    sect=[]
    for y, cells in sorted(sections.items()):
        palettes=[("minecraft:air","")]
        for t in cells.values():
            if t not in palettes: palettes.append(t)
        labels=[]
        for name,face in palettes:
            labels.append(body(field("Name",name),*([] if not face else [elem(10,"Properties",body(field("facing",face)))])))
        bits=max(4,(len(palettes)-1).bit_length())
        per=64//bits
        packed=[0]*((4096+per-1)//per)
        for (lx,ly,lz),t in cells.items():
            i=ly*256+lz*16+lx
            packed[i//per] |= palettes.index(t) << ((i%per)*bits)
        words=struct.pack(">i",len(packed))+b"".join(i.to_bytes(8,"big",signed=False) for i in packed)
        sect.append(body(byte("Y",y),elem(10,"block_states",body(list_tag("palette",10,labels),elem(12,"data",words)))))
    entities=[]
    for (x,y,z),count in barrels.items():
        if (x//16,z//16)!=(cx,cz): continue
        items=[] if count==0 else [body(byte("Slot",0),field("id","powah:steel_energized"),int_field("count",count))]
        entities.append(body(field("id","minecraft:barrel"),int_field("x",x),int_field("y",y),int_field("z",z),list_tag("Items",10,items)))
    return pack_nbt(int_field("xPos",cx),int_field("zPos",cz),
                    list_tag("sections",10,sect),list_tag("block_entities",10,entities))

def store_regions(world, blocks, barrels):
    byregion={}
    for cx,cz in sorted({(p[0]//16,p[2]//16) for p in blocks}):
        header,sectors=byregion.setdefault((cx//32,cz//32),(bytearray(8192),[]))
        raw=zlib.compress(chunk_bytes(cx,cz,blocks,barrels))
        entry=struct.pack(">i",1+len(raw))+b"\x02"+raw
        entry=entry.ljust(((len(entry)+4095)//4096)*4096,b"\x00")
        sector=2+sum(len(s)//4096 for s in sectors)
        span=len(entry)//4096
        loc=4*((cx%32)+32*(cz%32))
        header[loc:loc+4]=sector.to_bytes(3,"big")+bytes([span])
        sectors.append(entry)
    for (rx,rz),(header,sectors) in byregion.items():
        (world/"region"/f"r.{rx}.{rz}.mca").write_bytes(bytes(header)+b"".join(sectors))

with tempfile.TemporaryDirectory() as tmp:
    game=Path(tmp)
    run="6f1b51aa6dc02e35"
    world=game/"saves"/("craftai-powah-wire-"+run)
    (world/"region").mkdir(parents=True)
    lock=world/"session.lock";lock.touch()
    with gzip.open(world/"level.dat","wb") as f:
        f.write(pack_nbt(elem(10,"Data",body(int_field("GameType",1),byte("allowCommands",0),field("LevelName",world.name)))))
    start,scale=10,10000
    blocks,barrels,rows={},{},[]
    anchors=((6,64,8),(6,64,24),(6,64,-8))
    for a,case,c in zip(anchors,v.CASES,(4,6,0),strict=True):
        trench=case=="trench"; wrong=case=="wrong_face"
        profile=v.TRENCH if trench else v.SURFACE
        face="up" if wrong else "down" if trench else "west"
        dest=v.plus(a,(4,0,2))
        barrels[dest]=c
        blocks[a]=("powah:energy_cell_nitro","")
        blocks[v.plus(a,(3,0,0))]=("powah:energizing_rod_starter",face)
        blocks[v.plus(a,(4,0,0))]=("powah:energizing_orb","")
        blocks[dest]=("minecraft:barrel","")
        for p in profile: blocks[v.plus(a,p)]=("powah:energy_cable_starter","")
        if wrong: blocks[v.plus(a,(3,1,0))]=("powah:energy_cable_starter","")
        for x in range(5): blocks[v.plus(a,(x,-1,1))]=("minecraft:stone","")
        if trench:
            for x in (1,2): blocks[v.plus(a,(x,-1,0))]=("minecraft:stone","")
        rows.append(dict(lane=case,start=start,end=start+v.TICKS,cables=len(profile),exposed=0 if trench else 2,
                         clear_maintenance_cells=5,isolated_backing_cables=1 if wrong else 0,backing_end=0,backing_peak=0,bound=True,live_receiver=not wrong,face=face,
                         source_side="down" if trench else "east",fed_pairs=c//2+1,iron_left=1,gold_left=1,
                         collected=c,barrel_count=c,batches=c//2,first_elapsed=-1 if wrong else 230,
                         last_elapsed=-1 if wrong else 900,source_end=v.ENERGY-c//2*scale-(0 if wrong else 500),
                         rod_end=0 if wrong else 500,orb_end=0,cable_end=0,rod_peak=0 if wrong else 900,
                         orb_peak=0 if wrong else 3800,cable_peak=0,anchor_xyz=list(a),barrel_xyz=list(dest)))
    def emit():
        events=[{"event":"launch","data":dict(run=run,world=world.name,mode="single_thin_creative",models=0)},
                {"event":"fixture","data":dict(recipe="powah:energizing/energized_steel",scaled_fe=scale,output_count=2,
                                            initial_source_per_lane=v.ENERGY,window=v.TICKS,input_limit=v.MAX_PAIRS,
                                            source_setup="precharged_normal_cell_only")},
                {"event":"start","data":{"tick":start}}, *({"event":"lane","data":r} for r in rows),
                {"event":"saved","data":dict(tick=start+v.TICKS,window=v.TICKS)}]
        (game/"powah-wiring-private.jsonl").write_text("\n".join(map(json.dumps,events))+"\n")
    def cli():
        return subprocess.run([sys.executable,"-B",str(Path(__file__).with_name("verify.py")),str(game),run],
                              text=True,capture_output=True,timeout=15)
    emit(); store_regions(world,blocks,barrels)
    positive=cli()
    assert positive.returncode==0 and "PASS powah_both_layouts_produced_and_wrong_face_blocked" in positive.stdout
    assert positive.stderr=="" and "steel=4" in positive.stdout and "steel=6" in positive.stdout
    saved=copy.deepcopy(rows);dest=v.plus(anchors[0],(4,0,2))
    barrels[dest]=0;store_regions(world,blocks,barrels)
    bad=cli()
    assert bad.returncode==1 and bad.stdout=="" and bad.stderr=="FAIL wiring_native_closeout\n"
    barrels[dest]=4;store_regions(world,blocks,barrels)
    rows[0]["source_end"]+=1;emit()
    bad=cli()
    assert bad.returncode==2 and "comparison_not_proved" in bad.stdout and "energy_conserved=false" in bad.stdout
    rows[:]=copy.deepcopy(saved);emit()
    cap=v.plus(anchors[1],(2,-1,0))
    blocks.pop(cap);store_regions(world,blocks,barrels)
    bad=cli()
    assert bad.returncode==1 and bad.stderr=="FAIL wiring_native_closeout\n"
    blocks[cap]=("minecraft:stone","")
    # Introducing one adjacent cable near the negative mount must defeat the proof.
    adjacent=v.plus(anchors[2],(2,1,0))
    blocks[adjacent]=("powah:energy_cable_starter","")
    store_regions(world,blocks,barrels)
    bad=cli()
    assert bad.returncode==1 and bad.stderr=="FAIL wiring_native_closeout\n"
    del blocks[adjacent]
    rows[2]["backing_peak"]=5
    store_regions(world,blocks,barrels);emit()
    bad=cli()
    assert bad.returncode==1 and bad.stderr=="FAIL wiring_native_closeout\n"
    rows[2]["backing_peak"]=0
    for r in rows:
        r.update(collected=0,barrel_count=0,batches=0,fed_pairs=1,first_elapsed=-1,last_elapsed=-1,
                 source_end=v.ENERGY,rod_end=0,orb_end=0,cable_end=0,rod_peak=0,orb_peak=0,cable_peak=0)
        barrels[tuple(r["barrel_xyz"])]=0
    store_regions(world,blocks,barrels);emit()
    zero=cli()
    assert zero.returncode==2 and "comparison_not_proved" in zero.stdout and not zero.stderr
    with subprocess.Popen([sys.executable,"-c",
                           "import fcntl,sys; f=open(sys.argv[1],'r+');fcntl.lockf(f,fcntl.LOCK_EX);print('held',flush=True);sys.stdin.readline()",str(lock)],
                          stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as proc:
        assert proc.stdout.readline()=="held\n"
        try:
            locked=cli()
            assert locked.returncode==1 and locked.stderr=="FAIL wiring_native_closeout\n"
        finally:
            proc.stdin.write("\n");proc.stdin.flush()
print("PASS synthetic Anvil positive, missing output, bad energy, uncovered trench, connected/energized wrong-face mount, all-zero and live-lock controls")
