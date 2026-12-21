"""Public SDK receipt and independent native closed-save checks; no game or provider."""
import gzip
import json
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
import uuid
from unittest.mock import patch

from closeout import CASES, END, IRON, MATERIALS, closeout
import scorer

def text(s):
    b=s.encode()
    return struct.pack(">H",len(b))+b
def encoding(v):
    def typ(x): return {int:3,str:8,list:9,dict:10,tuple:11}[type(x)]
    if type(v) is int: return struct.pack(">i",v)
    if type(v) is str: return text(v)
    if type(v) is dict: return b"".join(bytes([typ(x)])+text(k)+encoding(x) for k,x in v.items())+b"\0"
    if type(v) is tuple: return struct.pack(">i",len(v))+b"".join(map(encoding,v))
    if type(v) is list: return bytes([typ(v[0])])+struct.pack(">i",len(v))+b"".join(map(encoding,v))
    raise AssertionError("synthetic_nbt")
def nbt(p,x): p.write_bytes(gzip.compress(b"\x0a\0\0"+encoding(x),mtime=0))

class Closed(unittest.TestCase):
    def setUp(self):
        box=TemporaryDirectory();self.addCleanup(box.cleanup)
        self.game=Path(box.name)
        self.run="3"*16; name="locator-blind-local-"+self.run
        self.owner=uuid.UUID(int=2);self.body=uuid.UUID(int=3)
        self.world=self.game/"saves"/name
        (self.world/"playerdata").mkdir(parents=True)
        nbt(self.world/"level.dat",{"Data":{"LevelName":name,"GameType":1,"allowCommands":0,
           "DataPacks":{"Enabled":["file/craftai-blind-fixture-override"]},
           "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}})
        self.bag=self.world/"playerdata"/f"{self.body}.dat"
        nbt(self.bag,{"Dimension":"minecraft:overworld","UUID":(0,0,0,3),
                      "Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1},
                                   {"Slot":1,"id":"minecraft:iron_nugget","count":1}]})
        (self.world/"session.lock").write_bytes("☃".encode())
        self.pack=self.world/"datapacks/craftai-blind-fixture-override/data/mekanism/recipe/processing/iron/dust/from_ore.json"
        self.pack.parent.mkdir(parents=True)
        self.pack.write_text(json.dumps({"type":"mekanism:enriching","input":{"count":1,"item":"minecraft:iron_nugget"},
                                       "output":{"count":2,"id":"mekanism:dust_iron"}}))
        d=self.game/"owner-lua-control";d.mkdir()
        self.receipt=d/"private.jsonl"
        ready=("fixture_pose_ready",{"same_body":True,"near":True,"far_control_rejected":True,"no_movement":True,"stable_ticks":4})
        affirmed=("fixture_after_confirm_input",{"same_body":True,"near":True,"no_movement":True})
        self.rows=[("launch",{"world":name,"models":0,"actor":"local_substitute","goal":scorer.GOAL}),
                   ("staged",{"body":str(self.body),"owner":str(self.owner)}),
                   ("unconfirmed_a_valid",{"owner_not_confirmed":True,"same_live_a":True}),
                   self.sdk("cancelled",3,False,"read"),ready,affirmed]
        for i,(arm,material) in enumerate(zip(scorer.ARMS,MATERIALS,strict=True)):
            tick=10+3*i
            self.rows+=[("native_"+arm,{"tick":tick,"generation":int(arm=="changed"),"id":IRON,"material":material,"units":2,
                         "same_body_and_station":True,"opposite_input_rejected":True}),
                         self.sdk(arm,tick,True,"read" if arm=="cold" else "recall")]
        self.rows += [("withdrawal_input",{"physical_f7":True,"same_live_a":True,"within_20s":True}),
                      self.sdk("withdrawn",20,False,"read"),("saved",{"tick":23,"body":str(self.body)}),
                      *((k,{}) for k in END)]
        self.write(self.rows)

    def sdk(self,arm,tick,passed,method):
        return arm,{"tick":tick+1,"dispatchTick":tick,"current":passed,"sdk_ok":True,"before_expiry":True,"access":method}
    def write(self,rows):
        self.receipt.write_text("".join(json.dumps({"event":key,"data":value},ensure_ascii=False)+"\n"
                                        for key,value in rows),encoding="utf-8")
        self.receipt.chmod(0o600)
    def test_exact_pipeline_with_substitutes_only(self):
        got=closeout(self.game,self.run)
        self.assertEqual(got["steps"],[1,1,1])
        self.assertEqual(got["net_locator_steps"],0)
        self.assertEqual(got["real_model_calls"],0)
        self.assertIs(got["true_model_learning_demonstrated"],False)
    def test_real_gson_utf8_style_and_malformed_bytes(self):
        raw=self.receipt.read_bytes()
        goal=scorer.GOAL.encode("utf-8")
        self.assertIn(goal,raw)
        got=closeout(self.game,self.run)
        self.assertNotIn(scorer.GOAL,json.dumps(got,ensure_ascii=False))
        self.receipt.write_bytes(raw.replace(goal,b"\xff"+goal[1:],1))
        with self.assertRaises(UnicodeDecodeError): closeout(self.game,self.run)

    def test_same_id_reload_eligibility_negatives(self):
        for name,key,value in (
            ("native_changed","generation",0),("native_changed","id","different"),
            ("native_changed","material","minecraft:iron_ore"),("native_changed","tick",10),
            ("native_changed","same_body_and_station",False),("native_changed","opposite_input_rejected",False),
            ("changed","dispatchTick",11),("changed","current",False),("changed","access","read"),
            ("cold","sdk_ok",False),("warm","before_expiry",False),("launch","actor","model"),
            ("launch","goal","先查配方"),("withdrawn","current",True)):
            self.write([(n,r|{key:value} if n==name else r) for n,r in self.rows])
            with self.assertRaises(ValueError): closeout(self.game,self.run)
        self.write(self.rows)
        self.pack.write_text("{}")
        with self.assertRaises(ValueError): closeout(self.game,self.run)
    def test_closed_file_and_scope(self):
        self.write(self.rows[:-1])
        with self.assertRaises(ValueError): closeout(self.game,self.run)
        self.write(self.rows)
        self.receipt.write_bytes(self.receipt.read_bytes()[:-1])
        with self.assertRaises(ValueError): closeout(self.game,self.run)
        self.write(self.rows)
        with patch("closeout.not_locked",return_value=False):
            with self.assertRaises(ValueError): closeout(self.game,self.run)
    def test_runner_sources_remain_mode_bound_and_deny_without_real_session(self):
        from driver import child_exact, FLAGS
        from run_disposable import offline_compile,supervisor_source
        self.assertTrue(offline_compile())
        self.assertIn("review-single-world-blind-local-sdk-r1",supervisor_source())
        lineage={660:(440,10),440:(1,9)}
        argv=[*FLAGS,("-Dcraftai.live.game="+str(self.game)).encode(),("-Dcraftai.live.run="+self.run).encode()]
        lookup=lambda opts:child_exact(660,440,9,self.run,self.game,lineage.__getitem__,lambda p:440,lambda p:opts)
        self.assertTrue(lookup(argv))
        self.assertFalse(lookup([*argv,b"-Dcraftai.live.mode=enrichment_owner_profile_witness"]))
        self.assertFalse(lookup([*argv,b"-Dcraftai.live.blind_local_fixture.explicit=false"]))
        self.assertFalse(lookup([x for x in argv if x!=FLAGS[0]]))

if __name__=="__main__": unittest.main()
