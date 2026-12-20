"""Tests exact new event gate and native-driver plan with offline doubles only."""
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import unittest

import checkout_gate as gate
import run_review_display as runner
import drive_plan as driver

UI="""ui body_client_ack
ui cancel_dialog_seen
ui cancelled_gui
ui confirm_dialog_seen
ui yes_focus_verified
ui approve_input_requested
ui approve_key_received
ui withdrawal_input_requested
ui withdrawal_key_seen
"""

class Entry(unittest.TestCase):
    def setUp(self):
        self.temp=TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.runner=Path(self.temp.name)
        self.home=self.runner/"owner-native-profile-r1.AbCdEf09"
        self.home.mkdir(mode=0o700)
        self.game=self.home/"game"
        self.controls=self.game/"owner-lua-control"
        self.controls.mkdir(parents=True)
        self.key=self.controls/"key.request"
        self.trace=self.game/"owner-lua-phase.private"
        self.nonce="2"*16
    def private(self,path,raw):
        path.write_text(raw)
        path.chmod(0o600)
    def test_one_shot_key(self):
        arm=self.home/"run.private"
        self.private(arm,"owner-native-profile-r1 "+self.nonce+"\n")
        self.assertTrue(runner.claim(self.home,self.nonce))
        with self.assertRaises(FileExistsError): runner.claim(self.home,self.nonce)
        (self.home/"claimed.private").rmdir()
        for bad in ("owner-lua-seam-confirm-r3 "+self.nonce+"\n","owner-native-profile-r1 "+"9"*16+"\n",
                    "owner-native-profile-r1 "+self.nonce+"\nextra\n"):
            self.private(arm,bad)
            self.assertFalse(runner.claim(self.home,self.nonce))
        self.assertIsNone(runner.run_once(["publish",str(arm)]))
    def test_input_closeout_binding(self):
        self.private(self.trace,UI)
        self.private(self.key,"5 withdraw\n")
        self.assertTrue(runner.input_closeout(self.game,5))
        self.assertFalse(runner.input_closeout(self.game,6))
        alternate=UI.replace("ui yes_focus_verified","ui focus_input_requested\nui yes_focus_verified")
        self.private(self.trace,alternate)
        self.assertFalse(runner.input_closeout(self.game,5))
        self.private(self.key,"6 withdraw\n")
        self.assertTrue(runner.input_closeout(self.game,6))
        for wrong in ("5 withdraw\n","6 accept\n","6 withdraw","6 withdraw\n7 accept\n","7 withdraw\n"):
            self.private(self.key,wrong)
            self.assertFalse(runner.input_closeout(self.game,6))
        self.private(self.key,"6 withdraw\n")
        for wrong in (UI,alternate+"fixture server\n",alternate+"ui approve_key_received\n",
                      alternate.replace("ui withdrawal_key_seen\n","")):
            self.private(self.trace,wrong)
            self.assertFalse(runner.input_closeout(self.game,6))
        self.private(self.trace,alternate)
        tmp=self.key.with_suffix(".forged")
        self.key.rename(tmp)
        self.key.symlink_to(tmp)
        self.assertFalse(runner.input_closeout(self.game,6))
    def test_native_driver_doubles(self):
        for order in [("key","escape","key","accept","withdraw"),("key","escape","key","tab","accept","withdraw"),
                      ("key","escape","key","tab","withdraw","withdraw")]:
            sent=[]; report=[]
            def do(*args):
                if args[0] in {"search","getwindowfocus"}: return "90\n"
                if args[0]=="windowfocus": return ""
                sent.append(args[-1]); n=len(sent)
                self.key.write_text(f"{n+1} {order[n] if n<len(order) else 'key'}\n")
                return ""
            self.key.write_text("1 key\n")
            with patch("drive_local_xvfb.xdo",side_effect=do),patch.dict(os.environ,
                   {"DISPLAY":":81","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
                good=runner.drive_seam(self.key,lambda _:True,lambda:True,lambda *r:report.append(r))
            self.assertEqual(good,order[4]!="withdraw" or order[3]=="accept")
            if good:
                self.assertEqual(sent[-2:],["Return","ctrl+shift+F7"])
                self.assertEqual(report[-1],("complete",len(order)))
            else:
                self.assertNotIn("ctrl+shift+F7",sent)
    def test_exact_profile_child(self):
        ident={660:(440,150),440:(1,100),700:(1,151)}
        args=[*driver.FLAGS,("-Dcraftai.live.run="+self.nonce).encode(),
              ("-Dcraftai.live.game="+str(self.game)).encode()]
        def child(pid,candidate):
            return driver.child_exact(pid,440,100,self.nonce,self.game,ident.__getitem__,lambda _:440,lambda _:candidate)
        self.assertTrue(child(660,args))
        self.assertFalse(child(700,args))
        for value in args:  # all 6 mode, three bools, run and game properties
            key=value.partition(b"=")[0]
            self.assertFalse(child(660,[v for v in args if v!=value]))
            for bad in (value,key+b"=contradictory",key,key+b"="):
                self.assertFalse(child(660,[bad,*args]),(value,bad,"first"))
                self.assertFalse(child(660,[*args,bad]),(value,bad,"last"))
            self.assertTrue(child(660,[*args,key+b".other=value"]))
        self.assertFalse(child(660,[*args,b"--offline"]))
        old=[b"-Dcraftai.live.mode=enrichment_owner_lua_seam" if v==driver.MODE else v for v in args]
        self.assertFalse(child(660,old))
    def test_exact_event(self):
        sha="a"*40
        env={"GITHUB_ACTIONS":"true","RUNNER_ENVIRONMENT":"github-hosted","GITHUB_REPOSITORY":gate.REPO,
             "GITHUB_REF":gate.REF,"GITHUB_EVENT_NAME":"push","GITHUB_RUN_ATTEMPT":"1","GITHUB_SHA":sha,
             "CRAFTAI_OWNER_PROFILE_GITHUB_GATE":"one-native-owner-production-profile-r1"}
        row={"repository":{"full_name":gate.REPO},"ref":gate.REF,"before":"0"*40,"after":sha,
             "created":True,"deleted":False,"forced":False}
        self.assertTrue(gate.exact_event(env,row))
        for k,bad in [("GITHUB_RUN_ATTEMPT","2"),("GITHUB_REF","refs/heads/qa/mekanism-enrichment-owner-lua-seam-confirm-r3"),
                      ("GITHUB_EVENT_NAME","workflow_dispatch"),("GITHUB_SHA","b"*40),("RUNNER_ENVIRONMENT","self-hosted")]:
            self.assertFalse(gate.exact_event(env|{k:bad},row))
        for k,bad in [("before","b"*40),("after","b"*40),("created",1),("deleted",True),("forced",True)]:
            self.assertFalse(gate.exact_event(env,row|{k:bad}))

if __name__=="__main__": unittest.main()
