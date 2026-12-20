"""Run exact driver and verifier with substitutes. Never opens a display or game."""
import fcntl
import gzip
import json
import os
from pathlib import Path
import struct
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
import uuid

import checkout_gate as gate
import run_review_display as supervisor
from closeout import END
from verify_trace import verify

RESULT="STATION_PREDICATE terminal=station_denied first=companion_sight captured_expected=yes"
PROGRESS="""game mod_ready
game world_requested
game integrated_seen
game body_staged
ui body_client_ack
ui cancel_dialog_seen
ui cancelled_gui
case cancelled
callback queued
callback started
callback called
callback ending_observed
callback ended_ok
callback finish_observed
callback finished
callback settle_observed
callback settled
callback validated
ui confirm_dialog_seen
ui yes_focus_verified
ui approve_input_requested
ui approve_key_received
predicate companion_sight
captured_expected yes
approval_terminal station_denied
game close_started
game native_stopping
game native_stopped
game close_returned
"""

class NByte(int): pass
def text(s):
    raw=s.encode()
    return struct.pack(">H",len(raw))+raw
def typ(x):
    return {NByte:1,int:3,str:8,list:9,dict:10,tuple:11}[type(x)]
def encode(x):
    if isinstance(x,NByte): return struct.pack(">b",x)
    if type(x) is int: return struct.pack(">i",x)
    if type(x) is str: return text(x)
    if type(x) is dict: return b"".join(bytes([typ(v)])+text(k)+encode(v) for k,v in x.items())+b"\0"
    if type(x) is tuple: return struct.pack(">i",len(x))+b"".join(map(encode,x))
    if type(x) is list: return bytes([typ(x[0])])+struct.pack(">i",len(x))+b"".join(map(encode,x))
    raise AssertionError("fixture_synthetic_nbt")
def write_nbt(path,payload):
    path.write_bytes(gzip.compress(b"\x0a\0\0"+encode(payload),mtime=0))

class Entry(unittest.TestCase):
    def setUp(self):
        self.directory=TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.game=Path(self.directory.name)
        self.run="1"*16
        self.name="locator-owner-lua-"+self.run
        self.world=self.game/"saves"/self.name
        self.players=self.world/"playerdata"
        self.players.mkdir(parents=True)
        self.lock=self.world/"session.lock"
        self.lock.write_bytes("☃".encode())
        self.owner=uuid.UUID(int=2); self.body=uuid.UUID(int=3)
        self.bag=self.players/f"{self.body}.dat"
        body={"Dimension":"minecraft:overworld","UUID":(0,0,0,3),
              "Inventory":[{"Slot":NByte(0),"id":"minecraft:iron_ore","count":1}]}
        # The NBT parser returns plain int for game Byte tags.
        write_nbt(self.bag,body)
        write_nbt(self.world/"level.dat",{"Data":{"LevelName":self.name,"GameType":1,"allowCommands":NByte(0),
          "WorldGenSettings":{"dimensions":{"minecraft:overworld":{"generator":{"type":"minecraft:flat"}}}}}})
        self.progress=self.game/"owner-lua-phase.private"
        self.progress.write_text(PROGRESS)
        control=self.game/"owner-lua-control"; control.mkdir()
        self.receipt=control/"private.jsonl"
        self.key=control/"key.request"
        self.key.write_text("4 accept\n")
        self.key.chmod(0o600)
        self.rows=[("launch",{"world":self.name,"models":0}),
                   ("staged",{"owner":str(self.owner),"body":str(self.body)}),
                   ("cancelled",{"tick":4,"current":False,"native":0,"bound":False,"withdrawals":0}),
                   ("approval",{"tick":10,"terminal":"station_denied","first":"companion_sight","captured_expected":"yes"}),
                   ("saved",{"tick":10,"body":str(self.body)}),*((s,{}) for s in END)]
        self.save(self.rows)
    def save(self,rows):
        self.receipt.write_text("".join(json.dumps({"event":k,"data":v})+"\n" for k,v in rows))
        self.receipt.chmod(0o600)
    def report(self,accepted=4): return supervisor.closeout_or_denied(self.game,self.run,accepted)
    def test_closed_actual_parser_and_kernel_lock(self):
        self.assertEqual(self.report(),RESULT)
        n=(
          "import fcntl,pathlib,sys;"
          "p=pathlib.Path(sys.argv[1]).open('r+b');fcntl.lockf(p,fcntl.LOCK_EX);"
          "print('locked',flush=True);sys.stdin.read()")
        with subprocess.Popen([sys.executable,"-c",n,str(self.lock)],stdin=subprocess.PIPE,
                               stdout=subprocess.PIPE,text=True) as other:
            self.assertEqual(other.stdout.readline(),"locked\n")
            self.assertIsNone(self.report())
            other.communicate("")
        self.assertEqual(self.report(),RESULT)
    def test_bad_trace_or_receipt(self):
        for tail in ("fixture server\n","ui withdrawal_input_requested\n","case owner_read\n","callback validated\n"):
            self.progress.write_text(PROGRESS+tail)
            self.assertIsNone(self.report())
        for item in ("callback ended_ok\n","game native_stopped\n","game close_returned\n"):
            self.progress.write_text(PROGRESS.replace(item,""))
            self.assertIsNone(self.report())
        self.progress.write_text(PROGRESS)
        for bad in (self.rows[:-1],self.rows+[self.rows[2]],self.rows[:3]+[
                     ("approval",self.rows[3][1]|{"first":"owner_sight"})]+self.rows[4:]):
            self.save(bad); self.assertIsNone(self.report())
        self.save(self.rows)
        self.receipt.write_bytes(self.receipt.read_bytes()[:-1])
        self.assertIsNone(self.report())
        self.save(self.rows); self.receipt.chmod(0o644)
        self.assertIsNone(self.report())
    def test_handmade_without_native_save_or_stdout_action(self):
        self.assertEqual(verify(self.game,closed=True,accepted=4),RESULT)
        self.bag.unlink()
        self.assertIsNone(self.report())
        cmd=[sys.executable,"-B",str(Path(supervisor.__file__)),"publish",str(self.progress)]
        out=subprocess.run(cmd,capture_output=True,check=False)
        self.assertNotEqual(out.returncode,0)
        self.assertNotIn(b"STATION_PREDICATE",out.stdout)
    def test_nbt_wrong_body(self):
        write_nbt(self.bag,{"Dimension":"minecraft:overworld","UUID":(0,0,0,4),
                          "Inventory":[{"Slot":NByte(0),"id":"minecraft:iron_ore","count":1}]})
        self.assertIsNone(self.report())
        self.bag.write_bytes(b"private garbage file")
        self.assertIsNone(self.report())
    def test_actual_driver_does_not_deliver_next_request(self):
        request=self.game/"key.request"
        for order in supervisor.ORDERS+(("key","escape","key","withdraw"),("key","escape","key","click 200 200")):
            sent=[]; trace=[]
            def xdo(*args):
                if args[0] in ("search","getwindowfocus"): return "90\n"
                if args[0]=="windowfocus": return ""
                sent.append(args[-1]); i=len(sent)
                request.write_text(f"{i+1} {order[i] if i<len(order) else 'withdraw'}\n")
                return ""
            request.write_text("1 key\n")
            with patch("drive_local_xvfb.xdo",side_effect=xdo),patch.dict(os.environ,
                    {"DISPLAY":":100","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
                result=supervisor.drive_confirmation(request,lambda _:True,lambda:True,lambda *r:trace.append(r))
            if order in supervisor.ORDERS:
                self.assertTrue(result); self.assertEqual(len(order),len(sent)); self.assertEqual(sent[-1],"Return")
            else:
                self.assertFalse(result); self.assertEqual(len(sent),3); self.assertEqual(trace[-1],("request_order",3))
            self.assertNotIn("ctrl+shift+F7",sent)
    def test_return_bound_count_focus_and_residual(self):
        self.assertEqual(self.report(4),RESULT)
        self.assertIsNone(self.report(5))
        with_tab=PROGRESS.replace("ui yes_focus_verified","ui focus_input_requested\nui yes_focus_verified")
        self.progress.write_text(with_tab)
        self.assertIsNone(self.report(4))
        self.key.write_text("5 accept\n")
        self.assertEqual(self.report(5),RESULT)
        self.assertIsNone(self.report(4))
        for row in ("6 withdraw\n","5 withdraw\n","5 accept","5 accept\n6 withdraw\n","6 key\n",
                    "4 accept\n","5 click 123 456\n","5 accept\n5 accept\n"):
            self.key.write_text(row)
            self.assertIsNone(self.report(5),row)
        self.key.write_text("5 accept\n")
        self.progress.write_text(with_tab.replace("ui focus_input_requested\n",""))
        self.assertIsNone(self.report(5))
        self.progress.write_text(with_tab.replace("ui focus_input_requested\n","ui focus_input_requested\n"*2))
        self.assertIsNone(self.report(5))
        self.progress.write_text(with_tab)
        self.key.rename(self.key.with_suffix(".other"))
        self.key.symlink_to(self.key.with_suffix(".other"))
        self.assertIsNone(self.report(5))
    def test_exact_event_and_legacy_rejection(self):
        sha="a"*40
        env={"GITHUB_ACTIONS":"true","RUNNER_ENVIRONMENT":"github-hosted","GITHUB_REPOSITORY":gate.REPO,
             "GITHUB_REF":gate.REF,"GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1","GITHUB_SHA":sha,
             "CRAFTAI_OWNER_STATION_PREDICATE_GITHUB_GATE":"one-native-owner-station-predicate-r1"}
        event={"repository":{"full_name":gate.REPO},"ref":gate.REF,"before":"0"*40,"after":sha,
               "created":True,"deleted":False,"forced":False}
        self.assertTrue(gate.exact_event(env,event))
        for key,bad in [("GITHUB_RUN_ATTEMPT","2"),("GITHUB_REF","refs/heads/qa/mekanism-enrichment-owner-lua-seam-confirm-r3"),
                       ("GITHUB_EVENT_NAME","workflow_dispatch"),("GITHUB_SHA","b"*40),("RUNNER_ENVIRONMENT","self-hosted")]:
            self.assertFalse(gate.exact_event(env|{key:bad},event))
        for key,bad in [("before","b"*40),("after","b"*40),("created",1),("deleted",True),("forced",True)]:
            self.assertFalse(gate.exact_event(env,event|{key:bad}))

if __name__=="__main__": unittest.main()
