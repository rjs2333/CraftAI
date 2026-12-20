#!/usr/bin/env python3
"""Bounded local EOF/receipt rejection fixtures. No hostname, game or provider."""
from copy import deepcopy
import json
from pathlib import Path
import struct
import subprocess
from tempfile import TemporaryDirectory
from unittest.mock import patch
import uuid

import verify_save as v
import yaml


def reject(probe):
    try: probe()
    except (ValueError,KeyError,OSError,AssertionError): return
    raise AssertionError("bad lifecycle evidence accepted")


def run():
    run="1234567890abcdef"
    name="locator-lua-"+run
    owner,body=uuid.UUID(int=101),uuid.UUID(int=102)
    rows=[{"run":run,"world":name,"neo":"21.1.267","models":0},{"owner":str(owner),"companion":str(body)},{"tick":10}]
    rows.extend({"tick":11+i,"lua_calls":1,"positive":a,"samples":b,"lease":c,"generation":d}
                for i,(_,(a,b,c,d)) in enumerate(v.CALLS.items()))
    rows.append({"tick":20,"owner":str(owner),"companion":str(body),"world":name,"models":0})
    wn={"Data":{"LevelName":name,"GameType":1,"allowCommands":0,
                "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}}
    bn={"UUID":struct.unpack(">4i",body.bytes),"Dimension":"minecraft:overworld",
        "Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1}]}
    cfg={"isolated_fixture":True,"enabled":True,"owner":str(owner),"dimension":"minecraft:overworld",
         "companions":[str(body)],"sites":[{"x":2,"y":80,"z":1,"block":"mekanism:enrichment_chamber","kind":"station"}],
         "radius":6,"bag_ledger_enabled":True}
    with TemporaryDirectory(prefix="lifecycle-closeout-") as raw:
        g=Path(raw); world=g/"saves"/name
        (world/"playerdata").mkdir(parents=True)
        (world/"serverconfig").mkdir()
        config=world/"serverconfig/worksite-observer.json"
        config.write_text(json.dumps(cfg))
        log=g/"locator-native-private.jsonl"
        def write(events):
            log.write_text("".join(json.dumps({"event":k,"data":row})+"\n" for k,row in zip(v.STAGES,events)))
        write(rows)
        with patch.object(v,"nbt",side_effect=lambda p:wn if p.name=="level.dat" else bn),patch.object(v,"not_locked",return_value=True) as lock:
            got=v.closeout(g,run)
            assert got["live_lua_calls"]==9 and got["successful_lua_calls"]==got["native_samples"]==3
            assert not got["physical_second_world_tested"] and got["model_requests"]==0 and lock.call_count==2
            for key,edit in (
                ("lua_recall",{"lua_calls":0}),("lua_withdrawn",{"samples":3}),("lua_stale_grant",{"generation":2}),
                ("lua_fresh_no_note",{"positive":True}),("lua_expired",{"lease":"ACTIVE"}),
                ("lua_wrong_world_permit",{"samples":4}),("lua_wrong_body_permit",{"positive":True}),("saved",{"models":1})):
                changed=deepcopy(rows);changed[v.STAGES.index(key)].update(edit);write(changed);reject(lambda:v.closeout(g,run))
            write(rows)
            leftover=world/"serverconfig/enrichment-locator-host-v1";leftover.touch()
            reject(lambda:v.closeout(g,run));leftover.unlink()
            bn["Inventory"][0]["count"]=0;reject(lambda:v.closeout(g,run));bn["Inventory"][0]["count"]=1
            lock.return_value=False;reject(lambda:v.closeout(g,run))

    directory=Path(__file__).resolve().parent
    doc=yaml.load((directory/"live.review.yml").read_text(),Loader=yaml.BaseLoader)
    job=doc["jobs"]["pinned-keyless-one-world"]
    assert set(doc["on"])=={"push"} and doc["permissions"]=={"contents":"read"} and "environment" not in job
    assert "secrets." not in str(job) and "upload-artifact" not in str(job)
    subprocess.run(["bash","-n",str(directory/"run-ci.sh")],check=True)
    print("PASS closure rejects malformed native lifecycle, stale grants, wrong scope success, edited bag and active locks")
    print("PASS exact fresh-branch keyless workflow syntax; no model, client or Lua world executed")


if __name__=="__main__": run()
