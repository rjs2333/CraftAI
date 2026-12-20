#!/usr/bin/env python3
"""Synthetic Anvil and OS-lock fail-closed controls; never a live result."""
from copy import deepcopy
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zlib
from region_check import STOCK, verify_mek_regions

REQ={"enrich":("mekanism:enrichment_chamber",[0,3]),
     "separator":("mekanism:electrolytic_separator",[0,1,2,3]),
     "solar":("mekanism:solar_neutron_activator",[2,3]),
     "tank":("mekanism:basic_fluid_tank",[])}


def text(s):
    x=s.encode();return struct.pack(">H",len(x))+x


def tag(k,name,data):return bytes([k])+text(name)+data

def i(k,v):return tag(3,k,struct.pack(">i",v))

def b(k,v):return tag(1,k,bytes([v]))

def string(k,v):return tag(8,k,text(v))

def compound(*rows):return b"".join(rows)+b"\0"

def arr(k,v):return tag(11,k,struct.pack(">i",len(v))+b"".join(struct.pack(">i",x) for x in v))

def write_region(world,rows,corrupt=False):
    entities=[]
    for row in rows:
        x,y,z=row["pos"]
        values=[i("x",x),i("y",y),i("z",z),string("id",row["block"])]
        if row["native_config"]:
            values.append(tag(10,"component_config",compound(*[
                arr(k,v) if k.startswith("config") else b(k,v) for k,v in row["native_config"].items()])))
        entities.append(compound(*values))
    raw=b"\x0a\0\0"+compound(i("xPos",0),i("zPos",0),tag(9,"block_entities",
        b"\x0a"+struct.pack(">i",len(entities))+b"".join(entities)))
    data=b"bad deflate" if corrupt else zlib.compress(raw)
    header=b"\x00\x00\x02\x01"+bytes(8192-4)
    payload=struct.pack(">i",len(data)+1)+b"\x02"+data
    (world/"region/r.0.0.mca").write_bytes(header+payload+bytes(4096-len(payload)))


def check():
    with tempfile.TemporaryDirectory() as scratch:
        world=Path(scratch);(world/"region").mkdir();lock=world/"session.lock";lock.touch()
        rows,sites=[],[]
        for q,(label,(block,resources)) in enumerate(REQ.items()):
            coords=[1+q,64,4]
            cfg=deepcopy(STOCK[label])
            rows.append(dict(station=label,block=block,pos=coords,native_config=cfg))
            sites.append(dict(kind="station",x=coords[0],y=coords[1],z=coords[2],block=block))
        def reject(expected,ex=ValueError):
            try: verify_mek_regions(world,rows,sites)
            except ex as fail:
                if ex==ValueError: assert str(fail)==expected
            else: raise AssertionError("bad region control passed")
        write_region(world,rows);verify_mek_regions(world,rows,sites)
        rows[0]["native_config"]["config3"][2]=0;reject("mek_saved_config_disagrees")
        rows[0]["native_config"]["config3"][2]=4
        # A falsely self-consistent receipt cannot certify a setBlock default-NONE layout.
        original=rows[0]["native_config"]
        rows[0]["native_config"]={"config0":[0]*6,"eject0":0,"config3":[0]*6,"eject3":0}
        write_region(world,rows);reject("mek_saved_not_original_item_config")
        rows[0]["native_config"]=original
        write_region(world,rows)
        sites[1]["z"]+=1;reject("mek_saved_station_policy")
        sites[1]["z"]-=1
        write_region(world,rows,True);reject(None,zlib.error)
        write_region(world,rows)
        with subprocess.Popen([sys.executable,"-c", "import fcntl,sys; f=open(sys.argv[1],'r+'); fcntl.lockf(f,fcntl.LOCK_EX); print('held',flush=True);sys.stdin.readline()",str(lock)],
                              stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as proc:
            assert proc.stdout.readline()=="held\n"
            try: reject("mek_expected_stations_invalid")
            finally: proc.stdin.write("\n");proc.stdin.flush()
        verify_mek_regions(world,rows,sites)
    print("PASS synthetic zlib Anvil native modes/eject, station identity, corrupted chunk, real OS session lock (no game)")


if __name__=="__main__":check()
