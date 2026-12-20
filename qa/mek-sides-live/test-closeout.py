#!/usr/bin/env python3
"""Synthetic closeout verifier controls only; no Minecraft evidence."""
from contextlib import redirect_stdout
from copy import deepcopy
import gzip
import importlib.util
import io
import json
from pathlib import Path
import runpy
import struct
import subprocess
import sys
import tempfile
import uuid
import zlib

p=Path(sys.argv[1]).resolve(strict=True)
fixture=runpy.run_path(str(Path(__file__).with_name("test-region.py")))

spec=importlib.util.spec_from_file_location("wave_verify",p)
v=importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)

def elem(code,name,value):
    key=name.encode()
    return bytes([code])+struct.pack(">H",len(key))+key+value
def text(value):
    x=value.encode()
    return len(x).to_bytes(2,"big")+x
def compound(*items): return b"".join(items)+b"\0"
def write(path,*items):
    with gzip.open(path,"wb") as f: f.write(b"\x0a\0\0"+compound(*items))

with tempfile.TemporaryDirectory() as temp:
    game=Path(temp); run="5f6ed00130bde078"; world_name="craftai-wave-shared-"+run
    world=game/"saves"/world_name
    pd=world/"playerdata";pd.mkdir(parents=True)
    (world/"serverconfig").mkdir()
    lock=world/"session.lock"; lock.touch()
    body,owner=uuid.uuid4(),uuid.uuid4()
    write(world/"level.dat",elem(10,"Data",compound(elem(3,"GameType",struct.pack(">i",1)),
               elem(1,"allowCommands",b"\0"),elem(8,"LevelName",text(world_name)))))
    write(pd/(str(body)+".dat"),elem(8,"Dimension",text("minecraft:overworld")),
          elem(11,"UUID",struct.pack(">i",4)+body.bytes),elem(9,"Inventory",b"\x0a"+struct.pack(">i",1)
             +compound(elem(1,"Slot",b"\2"),elem(8,"id",text("minecraft:book")),elem(3,"count",struct.pack(">i",1)))))
    (world/"region").mkdir()
    rows,sites=[],[]
    for offset,(label,(block,tags)) in enumerate(fixture["REQ"].items()):
        x,y,z=1+offset,64,4
        cfg=deepcopy(fixture["STOCK"][label])
        rows.append(dict(station=label,block=block,pos=[x,y,z],native_config=cfg))
        sites.append(dict(kind="station",x=x,y=y,z=z,block=block))
    fixture["write_region"](world,rows)
    final_policy={"isolated_fixture":True,"enabled":False,"owner":str(owner),"dimension":"minecraft:overworld",
                  "companions":[str(body)],"sites":sites,"radius":6,"bag_ledger_enabled":True}
    policy=world/"serverconfig"/"worksite-observer.json"
    policy.write_text(json.dumps(final_policy))
    records=[dict(event="launch",data=dict(run=run,world=world_name,zero_model=True,loader="21.1.267",suite="mek_sides_readonly")),
             dict(event="summoned",data=dict(body=str(body),owner=str(owner)))]
    for i,(case,status,signature) in enumerate(v.CASES):
        t=i*3+1
        if i==v.AUTHORIZED: records.append(dict(event="revoked",data={"tick":t}))
        keys=("faces","channels")
        r=dict(caseId=case,status=status,luaCalls=1,inventoryUnchanged=True,originalUnchanged=True,**dict(zip(keys,signature)))
        records.append(dict(event="verified",data=dict(case=case,denied=i>=v.AUTHORIZED,armed_tick=t,verified_tick=t+1,result=r)))
    records.append(dict(event="saved",data=dict(cases=len(v.CASES),all_same_world=True,body=str(body),owner=str(owner),
                       slots=[dict(slot=2,count=1,item="minecraft:book")],zero_model=True,native_sites=rows)))
    trace=game/"craftai-wave-private.jsonl"
    def write_records(): trace.write_text("\n".join(map(json.dumps,records))+"\n")
    def reject(reason):
        try: v.main(game,run)
        except ValueError as e: assert str(e)==reason
        else: raise AssertionError("bad control passed")
    write_records()
    with redirect_stdout(io.StringIO()) as output: v.main(game,run)
    assert "PASS mek_sides_denied unavailable" in output.getvalue()
    final_policy["enabled"]=True;policy.write_text(json.dumps(final_policy))
    reject("final_policy_rebind_or_enabled")
    final_policy["enabled"]=False;policy.write_text(json.dumps(final_policy))
    records[-1]["data"]["slots"][0]["count"]=2;write_records()
    reject("saved_companion_inventory_mismatch")
    records[-1]["data"]["slots"][0]["count"]=1;write_records()
    records[2],records[3]=records[3],records[2];write_records()
    reject("wrong_case_policy_epoch")
    records[2],records[3]=records[3],records[2];write_records()
    with subprocess.Popen([sys.executable,"-c",
                           "import fcntl,sys; f=open(sys.argv[1],'r+'); fcntl.lockf(f,fcntl.LOCK_EX); print('held',flush=True);sys.stdin.readline()",str(lock)],
                          stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as proc:
        assert proc.stdout.readline()=="held\n"
        try: reject("world_or_lock_invalid")
        finally: proc.stdin.write("\n");proc.stdin.flush()
    with redirect_stdout(io.StringIO()): v.main(game,run)
    def cli():
        return subprocess.run([sys.executable,"-B",str(p),str(game),run],
                              capture_output=True,text=True,check=False,timeout=10)
    def reject_cli():
        result=cli()
        assert result.returncode==1, result.returncode
        assert result.stdout=="", "malformed input emitted stdout"
        assert result.stderr=="FAIL shared_native_verification\n", "malformed input leaked detail"
    def decoder_raises(file, klass):
        try: v.nbt(file)
        except klass: return
        raise AssertionError("bad control did not exercise the expected decoder failure")
    level=world/"level.dat"
    valid_nbt=level.read_bytes()
    # Real RFC 1952 header followed by an invalid reserved DEFLATE block type.
    level.write_bytes(bytes.fromhex("1f8b08000000000000ff07")+bytes(8))
    decoder_raises(level,zlib.error)
    reject_cli()
    level.write_bytes(valid_nbt[:-1])
    decoder_raises(level,EOFError)
    reject_cli()
    level.write_bytes(b"not_a_gzip_file")
    decoder_raises(level,gzip.BadGzipFile)
    reject_cli()
    level.write_bytes(valid_nbt)
    depth=12_000  # CPython native JSON nesting limit can differ from sys.getrecursionlimit().
    deep="["*depth+"0"+"]"*depth
    try: json.loads(deep,object_pairs_hook=v.strict)
    except RecursionError: pass
    else: raise AssertionError("JSON nesting control did not exercise recursion")
    trace.write_text(deep)
    reject_cli()
    trace.write_bytes(b"x"*(128*1024))
    reject("bad_receipt_file")
    reject_cli()
    write_records()
    policy.write_text("["*3500+"0"+"]"*3500)  # Deliberately within policy byte cap.
    reject_cli()
    policy.write_text(json.dumps(final_policy))
    result=cli()
    assert result.returncode==0 and result.stderr==""
    assert result.stdout.startswith("PASS shared_native_one_world_verified_and_saved\n")
    assert str(game) not in result.stdout
    print("PASS synthetic native-NBT closeout: exact slots, phase order, revocation and live OS lock negatives")
    print("PASS CLI fixed nonzero error for corrupt deflate, truncated/bad gzip and nested JSON; valid CLI unchanged")
