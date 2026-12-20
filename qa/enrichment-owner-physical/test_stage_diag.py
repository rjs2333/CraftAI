from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import subprocess
import sys
import run_display

from drive_local_xvfb import drive
from stage_diag import latest,line,recover,log_probe,phase_probe,OUT,ERR
from run_display import java_child, stage_hashes
from hashlib import sha256
from types import SimpleNamespace

with TemporaryDirectory() as d:
    stage=Path(d)/"phase"
    captured=Path(d)/"log"
    req=Path(d)/"request"
    assert latest(stage)==("none",0)
    stage.write_text("0 mod_ready\n0 title_ready\n1 server_online\n2 native_body_online\n")
    assert latest(stage)==("native_body_online",2)
    for unsafe in ("0 USER@example.com\n","0 /private/person/saves\n","0 title_ready\n0 title_ready\n",
                   "2 title_ready\n1 native_body_online\n","2 server_online","0 server_online\n"*500):
        stage.write_text(unsafe)
        assert latest(stage)==("none",0)
    safe=line("next_request_timeout",4,True,"client_body_online",2)
    captured.write_text("PRIVATE_FAKE_ID\n"+safe+"\n")
    assert recover(captured)==safe
    for unsafe in (safe+" secret=abc",safe.replace("accepted=4","accepted=99"),
                   safe.replace("accepted=4","accepted=04"),safe.replace("child=1","child=9"),
                   safe.replace("phase=client_body_online","phase=user_path"),safe+"\n"+safe):
        captured.write_text(unsafe+"\n")
        assert recover(captured) is None
    # Individual fixed stream markers, including genuine logging prefix and arbitrary private payload.
    captured.write_bytes(b"fake @private\n[Render] "+OUT+b" state=PRIVATE\xff\n"+ERR+b"\n")
    assert log_probe(captured)==(True,True,True)
    captured.write_bytes(b"prefix_"+OUT+b"\n"+ERR)
    assert log_probe(captured)==(False,False,True)
    captured.write_bytes(OUT+b"\n"+ERR+b"\n"+ERR+b"\n")
    assert log_probe(captured)==(True,True,True)
    assert log_probe(captured,limit=len(OUT)+1)==(True,False,False)
    stage.write_text("0 mod_ready\n0 client_tick\n")
    assert phase_probe(stage)==("client_tick",0,True)
    captured.unlink()
    captured.symlink_to(stage)
    assert recover(captured) is None and log_probe(captured)==(False,False,False)

    parent=999
    ident={1001:(1000,9),1000:(999,8),999:(1,7),777:(1,8)}
    inode=SimpleNamespace(st_dev=9,st_ino=55)
    def probe(pid,leader_start=7,expected=(9,55),sid=parent):
        return java_child(pid,parent,leader_start,expected,ident.__getitem__,lambda _:inode,lambda _:sid)
    assert probe(1001) and not probe(parent) and not probe(777)
    assert not probe(1001,leader_start=8)
    assert not probe(1001,expected=(9,56)) and not probe(1001,sid=777)

    mods=Path(d)/"game"/"mods"
    mods.mkdir(parents=True)
    names={f"{n}.jar":sha256(b"test only").hexdigest() for n in range(4)}
    for n in names: (mods/n).write_bytes(b"test only")
    with patch("run_display.STAGE_DIGESTS",names):
        assert stage_hashes(mods.parent)
        (mods/"1.jar").write_bytes(b"modified")
        assert not stage_hashes(mods.parent)
        (mods/"1.jar").unlink()
        assert not stage_hashes(mods.parent)
    with patch("run_display.STAGE_DIGESTS",dict(list(names.items())[:3])):
        assert not stage_hashes(mods.parent)

    trace=[]
    def record(kind,n): trace.append((kind,n))
    with patch.dict("os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
        with patch("drive_local_xvfb.time.monotonic",side_effect=[0.0,271.0]):
            assert not drive(req,lambda _:True,trace=record)
        assert trace[-1]==("zero_request_timeout",0)
        req.write_text("1 key\n")
        with patch("drive_local_xvfb.time.monotonic",side_effect=[0.0,0.0,271.0]), patch(
                "drive_local_xvfb.xdo",side_effect=["95\n","","95",""]):
            assert not drive(req,lambda _:True,trace=record)
        assert trace[-1]==("next_request_timeout",1)
        with patch("drive_local_xvfb.xdo",side_effect=subprocess.CalledProcessError(1,["xdotool"])):
            assert not drive(req,lambda _:True,trace=record)
        assert trace[-1]==("x11_display_unavailable",0)
        with patch("drive_local_xvfb.xdo",side_effect=[subprocess.CalledProcessError(1,["xdotool"]),"960 600"]):
            assert not drive(req,lambda _:True,trace=record)
        assert trace[-1]==("window_lookup_empty",0)
        with patch("drive_local_xvfb.xdo",side_effect=["95\n","","98"]):
            assert not drive(req,lambda _:True,trace=record)
        assert trace[-1]==("wrong_focus",0)
        with patch("drive_local_xvfb.xdo",return_value="95\n") as xdo:
            assert not drive(req,lambda _:False,trace=record)
            assert [c.args[0] for c in xdo.call_args_list]==["search"]
        assert trace[-1]==("window_unbound",0)
        with patch("drive_local_xvfb.xdo",side_effect=["95\n","","95"]) as xdo, patch(
                "builtins.print",side_effect=AssertionError("driver must not print raw errors")):
            seen=iter((True,False))
            assert not drive(req,lambda _:next(seen),trace=record)
            assert [c.args[0] for c in xdo.call_args_list]==["search","windowfocus","getwindowfocus"]
        assert trace[-1]==("window_binding_lost",0)
        assert not drive(req,lambda _:True,alive=lambda:False,trace=record)
        assert trace[-1]==("wrapper_exited",0)
    home=Path(d)/"r2-home"
    profile=home/"inputs"/"mc"/"versions"/"nf"/"neoforge-21.1.267.json"
    profile.parent.mkdir(parents=True)
    profile.touch()
    jdk=Path(d)/"jdk21"
    java=jdk/"bin"/"java"
    java.parent.mkdir(parents=True)
    java.touch()
    runner=Path(d)/"jdk25"/"bin"/"java"
    runner.parent.mkdir(parents=True)
    runner.touch()
    (home/"headlessmc.jar").touch()
    auth=Path(d)/"xauth"
    auth.touch()
    env={"DISPLAY":":99","XAUTHORITY":str(auth),"JAVA_HOME":str(jdk),"PATH":"/usr/bin"}
    with patch.object(sys,"argv",["fake",str(home),str(profile),str(runner),"a"*16]), patch.dict(
            "os.environ",env,clear=True), patch.object(run_display,"fresh_game",return_value=True), patch.object(
            run_display,"consume_launch",return_value=True), patch.object(run_display.subprocess,"Popen",
            side_effect=OSError("PRIVATE_RAW_SENTINEL")) as refused:
        with patch.object(run_display,"stage_hashes",return_value=False):
            assert run_display.run_game()=="stage_digest_missing"
            assert refused.call_count==0
        with patch.object(run_display,"stage_hashes",return_value=True):
            assert run_display.run_game()=="launch_exec_error"
            assert refused.call_count==1    # fake, never actual desktop or Java
    # No arguments means it cannot even stage a path, and still emits a reconstructable fixed line.
    p=subprocess.run([sys.executable,"-B",str(Path(run_display.__file__))],capture_output=True)
    assert p.returncode!=0 and b"reason=launcher_contract" in p.stdout and b"PRIVATE_RAW_SENTINEL" not in p.stdout
print("PASS fixed diagnostics: no request, partial request, window lookup, focus, PID, wrapper exit, hostile input redaction")
