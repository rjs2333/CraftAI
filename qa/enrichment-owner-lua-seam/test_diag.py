"""Rehearse diagnosed failure boundaries; no real launcher, desktop, context, or model."""
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from types import SimpleNamespace
import json
import os
import struct
import subprocess
import sys
import zlib

from seam_diag import Report,progress,reconstruct,MAX_ACCEPTED
from run_review_display import run_once,closeout_or_denied

with TemporaryDirectory() as d:
    game=Path(d)
    phase=game/"owner-lua-phase.private"
    captured=game/"private.log"
    assert progress(None)["game"]=="none"
    phase.write_text("game mod_ready\ngame body_staged\nui approve_input_requested\nbinding attached\ncase owner_recall\ncallback ending_observed\nfixture callback_status\n")
    r=Report()
    r.game=game
    r.stage="input"
    r.input("wrapper_exited",4)
    assert "case=owner_recall callback=ending_observed fixture=callback_status" in r.render()
    assert MAX_ACCEPTED==6
    r.input("complete",6)
    assert r.driver=="complete" and r.accepted==6 and "accepted=6" in r.render()
    r.input("wrapper_exited",7)
    assert r.driver=="complete" and r.accepted==6
    captured.write_text("raw:/private/USER_UUID\n"+r.render()+"\n")
    assert reconstruct(captured)==r.render() and "private/" not in r.render()
    for untrusted in (r.render()+" path=/private", r.render().replace("accepted=6","accepted=7"),
                      r.render().replace("callback_status","SECRET"),r.render()+"\n"+r.render()):
        captured.write_text(untrusted+"\n")
        assert reconstruct(captured) is None
    for untrusted in ("game body_staged\ncase SOMEONE\n","game body_staged","game mod_ready\n"*1000):
        phase.write_text(untrusted)
        assert progress(game)["game"]=="none"
    phase.unlink()
    phase.symlink_to(captured)
    assert progress(game)["game"]=="none"
    untrusted=game/"outside-game"
    untrusted.mkdir()
    (untrusted/"owner-lua-phase.private").write_text("game body_staged\n")
    alias=game/"redirect"
    alias.symlink_to(untrusted,target_is_directory=True)
    assert progress(alias)["game"]=="none"

    # Exercise the real supervisor preflight and failure paths with files and a fake Popen/driver.
    home=game/"owner-lua-seam-r3.a1b2c3d4"
    home.mkdir(mode=0o700)
    root=home/"game"
    (root/"mods").mkdir(parents=True)
    (root/"options.txt").touch()
    for name in ("worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar","craftai-locator-owner-lua-seam-witness.jar",
                 "Mekanism-1.21.1-10.7.19.85.jar","mineai-0.1.4-neoforge-1.21.1.jar"):
        (root/"mods"/name).touch()
    (home/"headlessmc.jar").touch()
    profile=home/"inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
    profile.parent.mkdir(parents=True)
    profile.write_text(json.dumps({"id":"neoforge-21.1.267","inheritsFrom":"1.21.1",
                                   "mainClass":"cpw.mods.bootstraplauncher.BootstrapLauncher"}))
    hmc_java=game/"java"
    hmc_java.touch()
    auth=game/"xauth"
    auth.touch()
    env={"CRAFTAI_OWNER_LUA_SEAM_GATE":"review-single-world-confirm-r3","DISPLAY":":99","XAUTHORITY":str(auth),
         "RUNNER_TEMP":str(game),"JAVA_HOME":str(game),"PATH":"/bin"}
    args=[str(home),str(profile),str(hmc_java),"1"*16]
    with patch.dict(os.environ,env,clear=True):
        r=Report()
        assert run_once(args,r) is None and r.stage=="pins" and r.game is None   # empty fakes never start
        with patch("run_review_display.exact",return_value=True),patch("run_review_display.claim",return_value=True),patch(
                "run_review_display.subprocess.Popen",side_effect=OSError("RAW_SENTINEL")):
            r=Report()
            try: run_once(args,r)
            except OSError: pass
            else: raise AssertionError("launch refusal did not propagate to supervisor gate")
            assert r.stage=="spawn" and "RAW_SENTINEL" not in r.render()
        (home/"native-client.private").unlink()
        def dead_input(_path,_bound,_alive,report_input):
            report_input("wrapper_exited",0)
            return False
        with patch("run_review_display.exact",return_value=True),patch("run_review_display.claim",return_value=True),patch(
                "run_review_display.subprocess.Popen",return_value=SimpleNamespace(pid=999)),patch(
                "run_review_display.proc_identity",return_value=(1,2)),patch(
                "run_review_display.drive_seam",side_effect=dead_input),patch("run_review_display.stop_private"):
            r=Report()
            assert run_once(args,r) is None and r.stage=="input" and r.driver=="wrapper_exited"
    for error in (zlib.error("RAW_GZIP"),struct.error("RAW_UUID")):
        def reject(_game,_run,observe):
            observe("policy_absent")
            raise error
        with patch("run_review_display.closeout",side_effect=reject):
            r=Report()
            r.stage="save_readback"
            assert closeout_or_denied(game,"1"*16,r.save_progress) is None and r.save=="policy_absent"
            assert "RAW_" not in r.render()
    p=subprocess.run([sys.executable,"-B",str(Path(__file__).with_name("run_review_display.py"))],capture_output=True)
    assert p.returncode==1 and b"stage=entry" in p.stdout and p.stderr==b"FAIL owner_lua_seam_review\n"
print("PASS data-free split diagnostics for no-input, callback, launch, private gzip/NBT and malicious log")
