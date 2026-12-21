"""Synthetic wire, save and first-push controls; not a Minecraft or model test."""
import gzip,json,struct
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest,uuid
from unittest.mock import patch

from closeout import closeout,for_report
from outer import assay,local_substitute
from bridge import Denied
from host_assay import GOAL
import checkout_gate as gate

RUN="3"*16
ID="mekanism:processing/iron/dust/from_ore"
ORE="minecraft:iron_ore"


def pack(v):
    codes={int:3,str:8,list:9,dict:10,tuple:11}
    if type(v) is str:
        b=v.encode(); return struct.pack(">H",len(b))+b
    if type(v) is int: return struct.pack(">i",v)
    if type(v) is tuple: return struct.pack(">i",len(v))+b"".join(map(pack,v))
    if type(v) is list: return bytes([codes[type(v[0])] if v else 0])+struct.pack(">i",len(v))+b"".join(map(pack,v))
    return b"".join(bytes([codes[type(x)]])+pack(k)+pack(x) for k,x in v.items())+b"\0"


def nbt(p,data):
    p.write_bytes(gzip.compress(b"\x0a\0\0"+pack(data)))


class Pipe:
    def __init__(self,*rows):
        self.items=[x.encode()+b"\n" for x in rows];self.sent=[]
    def take(self,_): pass
    def settimeout(self,_): pass
    def recv(self,n): return self.items.pop(0)[:n] if self.items else b""
    def sendall(self,data): self.sent.append(data)


class Review(unittest.TestCase):
    def setup_save(self):
        d=TemporaryDirectory();self.addCleanup(d.cleanup)
        self.game=Path(d.name)
        owner,body=tuple(uuid.UUID(int=n) for n in (1,3))
        world_name="locator-single-isolated-"+RUN
        world=self.game/"saves"/world_name
        files=world/"playerdata";files.mkdir(parents=True)
        (world/"session.lock").write_bytes("☃".encode())
        nbt(world/"level.dat",{"Data":{"LevelName":world_name,"GameType":1,"allowCommands":0,
          "DataPacks":{"Enabled":["vanilla"],"Disabled":[]},"WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}})
        nbt(files/f"{body}.dat",{"Dimension":"minecraft:overworld","UUID":(0,0,0,3),
          "Inventory":[{"Slot":0,"id":ORE,"count":1},{"Slot":1,"id":"minecraft:iron_nugget","count":1}]})
        control=self.game/"owner-lua-control";control.mkdir()
        self.receipt=control/"private.jsonl"
        def sdk(tick,current):
            return {"tick":tick,"dispatchTick":tick-1,"current":current,"sdk_ok":True,"access":"read","before_expiry":True}
        self.rows={
          "launch":{"world":world_name,"models":0,"actor":"keyless_fifo_single","goal":GOAL},
          "staged":{"owner":str(owner),"body":str(body)},
          "unconfirmed_a_valid":{"same_live_a":True,"owner_not_confirmed":True},"cancelled":sdk(5,False),
          "fixture_pose_ready":{"same_body":True,"near":True,"far_control_rejected":True,"no_movement":True,"stable_ticks":4},
          "fixture_after_confirm_input":{"same_body":True,"near":True,"no_movement":True},
          "native_cold":{"tick":10,"generation":0,"id":ID,"material":ORE,"units":2,"same_body_and_station":True,
                         "opposite_input_rejected":True},
          "cold":sdk(11,True),"read_window":{"since_yes_ms":130},
          "withdrawal_input":{"physical_f7":True,"same_live_a":True,"within_20s":True},"withdrawn":sdk(20,False),
          "revoke_window":{"dispatch_f7_since_yes_ms":155,"denial_since_yes_ms":380},"saved":{"tick":24,"body":str(body)},
          **{name:{} for name in ("close_started","native_stopping","native_stopped","close_returned")},
        }
        self.write()

    def write(self,changes=None):
        rows=self.rows|(changes or {})
        self.receipt.write_text("".join(json.dumps({"event":k,"data":v},ensure_ascii=False)+"\n" for k,v in rows.items()))
        self.receipt.chmod(0o600)

    def test_real_sdk_shape_synthetic_closeout_and_no_private_fields(self):
        self.setup_save()
        r=closeout(self.game,RUN)
        public=for_report(r,(11,130,380,ID,ORE,2))
        self.assertEqual((public["real_lua_calls"],public["model_calls"],public["guard_remaining_ms"]),(3,0,19620))
        self.assertFalse(public["warm_recall"])
        self.assertNotIn(ORE,json.dumps(public))
        self.assertNotIn(GOAL,json.dumps(public,ensure_ascii=False))
        for wire in ((10,130,380,ID,ORE,2),(11,131,380,ID,ORE,2),(11,130,380,ID,"minecraft:dirt",2)):
            with self.assertRaises(ValueError): for_report(r,wire)

    def test_timing_revocation_and_save_negative(self):
        self.setup_save()
        for bad in ({"read_window":{"since_yes_ms":True}},
                    {"revoke_window":{"dispatch_f7_since_yes_ms":199,"denial_since_yes_ms":20000}},
                    {"revoke_window":{"dispatch_f7_since_yes_ms":129,"denial_since_yes_ms":380}},
                    {"revoke_window":{"dispatch_f7_since_yes_ms":400,"denial_since_yes_ms":380}},
                    {"withdrawal_input":{"physical_f7":False,"same_live_a":True,"within_20s":True}},
                    {"warm":{}},{"close_returned":{"faked":True}}):
            self.write(bad)
            with self.assertRaises(ValueError): closeout(self.game,RUN)
        self.write()
        with patch.dict(closeout.__globals__["closeout_fd"].__globals__,{"not_locked":lambda _:False}):
            with self.assertRaises(ValueError): closeout(self.game,RUN)

    def test_pipe_only_natural_goal_and_answer_binding(self):
        header="N1 "+RUN
        r=header+f" 1 current 11 130 {ID} {ORE} 2"
        n=header+" 2 denied 380"
        p=Pipe(header+" ready",r,n)
        self.assertEqual(assay(p,RUN,local_substitute),(11,130,380,ID,ORE,2))
        self.assertEqual(p.sent,[(header+" 1 read s1\n").encode(),(header+" 2 release\n").encode()])
        for a,b in ((r.replace(" 130 "," 20000 "),n),(r,n.replace(" 380"," 129")),(r,n.replace("denied","current")),
                    (r.replace(RUN,"a"*16),n),(r.replace(" 1 current"," 2 current"),n)):
            with self.assertRaises(Denied): assay(Pipe(header+" ready",a,b),RUN,local_substitute)

    def test_current_parent_event_never_accepts_old_run(self):
        env={"GITHUB_ACTIONS":"true","RUNNER_ENVIRONMENT":"github-hosted","GITHUB_REPOSITORY":gate.REPO,
             "GITHUB_REF":gate.REF,"GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1",
             "CRAFTAI_SINGLE_ISOLATED_GITHUB_GATE":"one-native-single-isolated-r3","GITHUB_SHA":"a"*40}
        event={"repository":{"full_name":gate.REPO},"ref":gate.REF,"before":gate.EMPTY,"after":"a"*40,
               "created":True,"deleted":False,"forced":False}
        self.assertTrue(gate.exact_event(env,event))
        for key,wrong in (("before",gate.PARENT),("created",1),("deleted",True),("forced",True),
                          ("ref","refs/heads/qa/mekanism-enrichment-blind-local-sdk-r1"),("after","d"*40)):
            self.assertFalse(gate.exact_event(env,event|{key:wrong}))
        self.assertFalse(gate.exact_event(env|{"GITHUB_RUN_ATTEMPT":"2"},event))


if __name__=="__main__": unittest.main()
