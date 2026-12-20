"""Public SDK receipt and independent native closed-save checks; no game or provider."""
import gzip
import json
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
import uuid
from unittest.mock import patch

from closeout import CASES, END, closeout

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
        self.run="3"*16; name="locator-owner-profile-"+self.run
        self.owner=uuid.UUID(int=2);self.body=uuid.UUID(int=3)
        self.world=self.game/"saves"/name
        (self.world/"playerdata").mkdir(parents=True)
        nbt(self.world/"level.dat",{"Data":{"LevelName":name,"GameType":1,"allowCommands":0,
           "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}})
        self.bag=self.world/"playerdata"/f"{self.body}.dat"
        nbt(self.bag,{"Dimension":"minecraft:overworld","UUID":(0,0,0,3),
                      "Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1}]})
        (self.world/"session.lock").write_bytes("☃".encode())
        d=self.game/"owner-lua-control";d.mkdir()
        self.receipt=d/"private.jsonl"
        tests=[(name,{"tick":i+10,"current":ok,"sdk_ok":True,"before_expiry":True,"access":"recall" if name=="owner_recall" else "read"})
               for i,(name,ok) in enumerate(CASES.items())]
        self.rows=[("launch",{"world":name,"models":0}),("staged",{"body":str(self.body),"owner":str(self.owner)}),
                     ("unconfirmed_a_valid",{"owner_not_confirmed":True,"same_live_a":True}),tests[0],("fixture_pose_ready",{"same_body":True,"near":True,"far_control_rejected":True,
                               "no_movement":True,"stable_ticks":4}),
                     ("fixture_after_confirm_input",{"same_body":True,"near":True,"no_movement":True}),
                     *tests[1:3],("fixture_other_site_ready",{"same_native_alternative":True,"near_and_visible":True,
                                 "powered_and_dual_acl":True}),tests[3],("withdrawal_input",{"physical_f7":True,
                                 "same_live_a":True,"within_20s":True}),tests[4],("saved",{"tick":19,"body":str(self.body)}),
                     *((k,{}) for k in END)]
        self.write(self.rows)
    def write(self,rows):
        self.receipt.write_text("".join(json.dumps({"event":key,"data":value})+"\n" for key,value in rows))
        self.receipt.chmod(0o600)
    def test_check_refusal_vs_success_not_internal_counts(self):
        status=closeout(self.game,self.run)
        self.assertEqual(status["real_lua_calls"],5)
        self.assertEqual(status["current_recipe_positive_receipts"],2)
        self.assertEqual(status["refused_reads"],3)
        self.assertIs(status["internal_recipe_getter_counts_observed"],False)
        self.assertIs(status["native_closed_and_stock_unchanged"],True)
    def test_reject_missing_sdk_or_before_expiry_or_competing_cause(self):
        for key,val in (("sdk_ok",False),("before_expiry",False),("current",True),("current",0),("native",0),("access","recall")):
            self.write([(k,v|{key:val} if k=="withdrawn" else v) for k,v in self.rows])
            with self.assertRaises(ValueError): closeout(self.game,self.run)
        for key in ("physical_f7","same_live_a","within_20s"):
            self.write([(k,v|{key:False} if k=="withdrawal_input" else v) for k,v in self.rows])
            with self.assertRaises(ValueError): closeout(self.game,self.run)
        self.write(self.rows[:-1])
        with self.assertRaises(ValueError): closeout(self.game,self.run)
        self.write(self.rows)
        self.receipt.write_bytes(self.receipt.read_bytes()[:-1])
        with self.assertRaises(ValueError): closeout(self.game,self.run)
    def test_reject_same_body_mismatch_and_lock(self):
        with patch("closeout.not_locked",return_value=False):
            with self.assertRaises(ValueError): closeout(self.game,self.run)
        nbt(self.bag,{"Dimension":"minecraft:overworld","UUID":(0,0,0,4),
                      "Inventory":[{"Slot":0,"id":"minecraft:iron_ore","count":1}]})
        with self.assertRaises(ValueError): closeout(self.game,self.run)

if __name__=="__main__": unittest.main()
