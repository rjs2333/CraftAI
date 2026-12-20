#!/usr/bin/env python3
"""Closeout rejection tests with synthetic save projections; no client start."""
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

HERE=Path(__file__).resolve().parent


def reject(probe):
    try: probe()
    except (ValueError,KeyError,OSError,AssertionError): return
    raise AssertionError("bad locator evidence passed")


def run():
    run="1234567890abcdef"
    name="craftai-locator-auto-"+run
    owner,body=uuid.UUID(int=101),uuid.UUID(int=102)
    stages=[
        {"run":run,"world":name,"neo":"21.1.267","models":0},
        {"owner":str(owner),"companion":str(body)},
        {"tick":10},
    ]
    def evidence(case_no,key,data):
        steps,news,native=data
        record={"tick":11+case_no,"visible_steps":steps,"new_native_samples":news,"native_samples":native,"registration_calls":0}
        if key=="rebuild": record["old_locator_samples"]=0
        if key=="revoked": record.update(stock_reads_after_revoke=0,comparator_reads_after_revoke=0)
        return record
    stages.extend(evidence(i,k,val) for i,(k,val) in enumerate(v.CASES.items()))
    stages.append({"tick":20,"owner":str(owner),"companion":str(body),"world":name,"pack":v.PACK,"models":0})
    world_nbt={"Data":{"LevelName":name,"GameType":1,"allowCommands":0,"DataPacks":{"Enabled":["vanilla",v.PACK]},
                       "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}}
    body_nbt={"UUID":struct.unpack(">4i",body.bytes),"Dimension":"minecraft:overworld",
              "Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1},{"Slot":1,"id":"minecraft:iron_nugget","count":1}]}
    cfg={"isolated_fixture":True,"enabled":False,"owner":str(owner),"dimension":"minecraft:overworld",
         "companions":[str(body)], "sites":[{"x":2,"y":80,"z":1,"block":"mekanism:enrichment_chamber","kind":"station"},
                       {"x":-2,"y":80,"z":1,"block":"mekanism:enrichment_chamber","kind":"station"}],
         "radius":6,"bag_ledger_enabled":True}
    with TemporaryDirectory(prefix="locator-closeout-") as raw:
        game=Path(raw)
        d=game/"saves"/name
        (d/"playerdata").mkdir(parents=True)
        (d/"serverconfig").mkdir()
        policy=d/"serverconfig/worksite-observer.json"
        policy.write_text(json.dumps(cfg))
        trace=game/"locator-native-private.jsonl"
        def write(values):
            trace.write_text("".join(json.dumps({"event":k,"data":row})+"\n" for k,row in zip(v.STAGES,values)))
        write(stages)
        with patch.object(v,"nbt",side_effect=lambda p:world_nbt if p.name=="level.dat" else body_nbt), \
             patch.object(v,"not_locked",return_value=True) as lock:
            x=v.closeout(game,run)
            assert x["actual_native_bridge_samples"]==7 and x["first_revisit_net_saving"]==1 and lock.call_count==2
            assert x["control_steps"]==[2,2] and x["auto_steps"]==[2,1] and x["auto_register_calls"]==0
            assert x["model_requests"]==x["live_lua_calls"]==0 and x["autonomous_learning_tested"] is False
            for case,bad in (("control_repeat",{"visible_steps":1}),("auto_cold",{"registration_calls":1}),
                             ("auto_warm",{"new_native_samples":0}),("explicit_b_off",{"new_native_samples":1}),
                             ("explicit_b_on",{"new_native_samples":0}),("changed",{"native_samples":5}),
                             ("rebuild",{"old_locator_samples":1}),("revoked",{"stock_reads_after_revoke":1}),
                             ("revoked",{"comparator_reads_after_revoke":1}),("saved",{"models":1})):
                changed=deepcopy(stages); changed[v.STAGES.index(case)].update(bad); write(changed)
                reject(lambda:v.closeout(game,run))
            write(stages)
            inv=body_nbt["Inventory"]
            inv.append({"Slot":2,"id":v.TARGET,"count":1})
            reject(lambda:v.closeout(game,run))
            inv.pop()
            world_nbt["Data"]["DataPacks"]["Enabled"]=["vanilla"]
            reject(lambda:v.closeout(game,run))
            world_nbt["Data"]["DataPacks"]["Enabled"].append(v.PACK)
            policy.write_text(json.dumps(cfg|{"enabled":True}))
            reject(lambda:v.closeout(game,run))
            policy.write_text(json.dumps(cfg))
            lock.return_value=False
            reject(lambda:v.closeout(game,run))

    flow=yaml.load((HERE/"live.review.yml").read_text(),Loader=yaml.BaseLoader)
    assert set(flow["on"])=={"push"} and flow["permissions"]=={"contents":"read"}
    job=flow["jobs"]["pinned-keyless-one-world"]
    assert "github.run_attempt == 1" in job["if"] and "github.event.created == true" in job["if"]
    assert "environment" not in job and "secrets." not in str(job) and "upload-artifact" not in str(job)
    subprocess.run(["bash","-n",str(HERE/"run-ci.sh")],check=True)
    print("PASS synthetic closed-save controls reject stale/missing native evidence, revocation reads, edited inventory and lock")
    print("PASS inactive one-shot keyless workflow syntax; no game, Lua or model started")


if __name__=="__main__": run()
