#!/usr/bin/env python3
"""Reuse independent synthetic save writer; insert native menu evidence and explicit bad cases."""
from pathlib import Path
import sys

here=Path(__file__).resolve().parent
base=here.parent/"mek-sides-live"/"test-closeout.py"
source=base.read_text()
source=source.replace('enumerate(fixture["REQ"].items())','enumerate([("enrich",fixture["REQ"]["enrich"])])')
source=source.replace('reject("wrong_case_policy_epoch")','reject("wrong_event_sequence")')
line='''        if i==v.AUTHORIZED: records.append(dict(event="revoked",data={"tick":t}))'''
assert source.count(line)==1
source=source.replace(line,'''        if i==v.AUTHORIZED:
            menu=dict(event="mek_menu",data=dict(tick=t-1,result={
                       "status":"native_menu_roundtrip","resource":"item","relative":"right","world":"north",
                       "nativeModes":["output","input_output","output"],"targetChanges":1,"otherFacesUnchanged":5,
                       "nativeOpenCount":1,"modeClicks":2,"allOtherResourcesUnchanged":True,"restored":True,
                       "menuClosed":True}))
            records.extend([menu,dict(event="revoked",data={"tick":t})])
''')
idx=source.index('    result=cli()\n    assert result.returncode==0')
source=source[:idx]+'''    original=menu["data"]["result"].copy()
    for key,value in {"resource":"energy","relative":"left","targetChanges":2,"otherFacesUnchanged":4,
                      "modeClicks":3,"allOtherResourcesUnchanged":False,"restored":False,"menuClosed":False,
                      "nativeModes":["output","input_output","input_output"]}.items():
        menu["data"]["result"]=original|{key:value}
        write_records()
        reject("wrong_native_menu_roundtrip")
        reject_cli()
    menu["data"]["result"]=original
    revoke=next(r["data"]["tick"] for r in records if r["event"]=="revoked")
    menu["data"]["tick"]=revoke
    write_records()
    reject("wrong_native_menu_epoch")
    reject_cli()
    menu["data"]["tick"]=revoke-1
    write_records()
    from copy import deepcopy
    bad=deepcopy(rows)
    bad[0]["native_config"]["config3"][2]=0
    fixture["write_region"](world,bad)
    reject("mek_saved_config_disagrees")
    reject_cli()
    records[-1]["data"]["native_sites"]=bad
    write_records()
    reject("mek_saved_not_original_item_config")
    reject_cli()
    records[-1]["data"]["native_sites"]=rows
    write_records()
    fixture["write_region"](world,rows)
'''+source[idx:]
exec(compile(source,str(base),"exec"),{"__file__":str(base),"__name__":"__main__"})
print("PASS fixed negative menu epoch, alternate resource/face, excess clicks, failed restoration and loss of invariance")
