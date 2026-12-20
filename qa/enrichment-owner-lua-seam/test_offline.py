"""Synthetic phase/bag refusals and driver sequence, not a game run."""
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import json
import uuid
import struct
import zlib
from contextlib import redirect_stdout,redirect_stderr
from io import StringIO

from drive_plan import drive_seam, child_exact, MODE
from verify_save import closeout, CASES, END


with TemporaryDirectory() as tmp:
    game=Path(tmp)
    run="1"*16
    name="locator-owner-lua-"+run
    world=game/"saves"/name
    (world/"playerdata").mkdir(parents=True)
    control=game/"owner-lua-control"
    control.mkdir()
    trace=control/"private.jsonl"
    first=uuid.UUID(int=2); partner=uuid.UUID(int=3)
    data={"Data":{"LevelName":name,"GameType":1,"allowCommands":0,
        "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}}
    body={"Dimension":"minecraft:overworld","UUID":[0,0,0,3],"Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1}]}
    okay=[("launch",{"world":name,"models":0}),("staged",{"owner":str(first),"body":str(partner)})]
    for i,(label,(status,count,active,w)) in enumerate(CASES.items(),1):
        okay.append((label,{"tick":i,"current":status,"native":count,"bound":active,"withdrawals":w}))
    okay += [("saved",{"tick":7,"body":str(partner)}),*((x,{}) for x in END)]
    def write(rows):
        trace.write_text("".join(json.dumps({"event":x,"data":r})+"\n" for x,r in rows))
    def refuse(rows):
        write(rows)
        try: closeout(game,run)
        except (OSError,ValueError,KeyError): return
        raise AssertionError("accepted invalid seam receipt")
    with patch("verify_save.nbt",side_effect=lambda p:data if p.name=="level.dat" else body), patch(
            "verify_save.not_locked",return_value=True):
        write(okay)
        assert closeout(game,run)["published_recipe_reads"]==2
        for key,value in (("native",3),("withdrawals",0),("current",True),("bound",True)):
            changed=[(x,r|{key:value} if x=="withdrawn" else r) for x,r in okay]
            refuse(changed)
        refuse([(x,r) for x,r in okay if x!="native_stopped"])
        (world/"serverconfig").mkdir()
        dangling=world/"serverconfig"/"worksite-observer.json"
        dangling.symlink_to(game/"absent")
        refuse(okay)
        dangling.unlink()
        body["Inventory"][0]["count"]=0
        refuse(okay)
    sent=[]
    request=control/"key.request"
    seq=["key","escape","key","click 340 290","withdraw"]
    request.write_text("1 key\n")
    def fake_xdo(*args):
        if args[0] in ("search","getwindowfocus"): return "95\n"
        if args[0]=="windowfocus": return ""
        sent.append(args)
        i=len(sent)
        if i<len(seq): request.write_text(f"{i+1} {seq[i]}\n")
        return ""
    with patch("drive_local_xvfb.xdo",side_effect=fake_xdo),patch.dict(
            "os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
        assert drive_seam(request,lambda _:True,lambda:True,lambda _kind,_seq:None)
    assert sent[-1][-1]=="ctrl+shift+F7" and len(sent)==5
    lineage={600:(444,150),444:(1,100),700:(1,151)}
    flags=[MODE,("-Dcraftai.live.run="+run).encode(),("-Dcraftai.live.game="+str(game)).encode()]
    def window(pid, start=100, args=flags, sid=444):
        return child_exact(pid,444,start,run,game,lineage.__getitem__,lambda _:sid,lambda _:args)
    assert window(600) and not window(444) and not window(700)
    assert not window(600,start=900) and not window(600,sid=700)
    assert not window(600,args=[b"-Dcraftai.live.mode=enrichment_owner_physical",*flags[1:]])
    assert not window(600,args=[*flags,b"--offline"])
    from run_review_display import closeout_or_denied
    output=StringIO()
    for e in (struct.error("PRIVATE_SENTINEL"),zlib.error("PRIVATE_SENTINEL"),RuntimeError("PRIVATE_SENTINEL")):
        with patch("run_review_display.closeout",side_effect=e),redirect_stdout(output),redirect_stderr(output):
            assert closeout_or_denied(game,run) is None
    assert not output.getvalue()
print("PASS isolated seam receipt, zero extra reads, withdrawn not expired, raw file denial and F7 sequence substitutes")
