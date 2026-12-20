"""Strict scope/closeout counterexamples. Never invokes the real desktop input executable."""
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from unittest.mock import patch

from drive_local_xvfb import drive, EXPECTED as SEQUENCE
from verify_scope import verify, EXPECTED

with TemporaryDirectory() as temp:
    game=Path(temp)
    run="a"*16
    control=game/"owner-physical-control"
    control.mkdir()
    file=control/"evidence.txt"
    file.write_text("\n".join(EXPECTED)+"\n")
    for label in ("a","b"):
        save=game/"saves"/f"locator-owner-{label}-{run}"
        save.mkdir(parents=True)
        (save/"level.dat").touch()
        (save/"session.lock").touch()
    assert verify(game,run)
    for expected,val in [("closed_no_scope","explicit_live 0"),("client_close_started 0","ttl_expired 0"),
                         ("native_stop_closed 0","explicit_live 1"),("a2_two_prior_leases_closed","only_middle_denied"),
                         ("a2_prior_leases_still_closed","no_post_fresh_check")]:
        ix=EXPECTED.index(expected)
        trace=EXPECTED.copy()
        trace[ix]=val
        file.write_text("\n".join(trace)+"\n")
        assert not verify(game,run)
    for drop in ("a2_two_prior_leases_closed","a2_prior_leases_still_closed","client_close_started 0",
                 "native_stop_closed 0","native_server_stopped 0","client_close_returned 0",
                 "b_clone_after_a1_lock","native_server_stopped 1","client_close_returned 2"):
        file.write_text("\n".join(x for x in EXPECTED if x!=drop)+"\n")
        assert not verify(game,run)
    out_of_order=EXPECTED.copy()
    first=out_of_order.index("native_server_stopped 0")
    second=out_of_order.index("b_clone_after_a1_lock")
    out_of_order[first],out_of_order[second]=out_of_order[second],out_of_order[first]
    file.write_text("\n".join(out_of_order)+"\n")
    assert not verify(game,run)
    file.write_text("\n".join(EXPECTED)+"\n")
    with subprocess.Popen(
        [sys.executable,"-c","import fcntl,sys; f=open(sys.argv[1],'r+b'); fcntl.lockf(f,fcntl.LOCK_EX);"
         "print('locked',flush=True); sys.stdin.read()",str(save/"session.lock")],
        stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,
    ) as child:
        try:
            assert child.stdout.readline().strip()=="locked"
            try: result=verify(game,run)
            except BlockingIOError: result=False
            assert not result
        finally:
            child.stdin.close()
    (save/"serverconfig").mkdir()
    (save/"serverconfig"/"enrichment-locator-host-v1").touch()
    assert not verify(game,run)

    with patch("drive_local_xvfb.xdo",side_effect=AssertionError("real desktop forbidden")):
        request=control/"key.request"
        with patch.dict("os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
            request.write_text("1 click 506 240\n")
            assert not drive(request, lambda _:True)
            request.write_text("42 key\n")
            assert not drive(request, lambda _:True)
        with patch.dict("os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"not-approved"}):
            request.write_text("1 key\n")
            assert not drive(request, lambda _:True)
    with patch("drive_local_xvfb.xdo",return_value="95\n") as one_query, patch.dict(
            "os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
        request.write_text("1 key\n")
        assert not drive(request,lambda _:False)
        assert one_query.call_args_list[0].args[0]=="search" and one_query.call_count==1
    used=[]
    def input_stub(*args):
        if args[0]=="search": return "95\n"
        if args[0]=="windowfocus": return ""
        if args[0]=="getwindowfocus": return "95\n"
        used.append(args)
        i=len(used)
        if i<len(SEQUENCE):
            action=SEQUENCE[i] if SEQUENCE[i]!="click" else "click 506 240"
            request.write_text(f"{i+1} {action}\n")
        return ""
    request.write_text("1 key\n")
    with patch("drive_local_xvfb.xdo",side_effect=input_stub), patch.dict(
            "os.environ",{"DISPLAY":":99","CRAFTAI_OWNER_PHYSICAL_ONE_SHOT":"approved_local_xvfb"}):
        assert drive(request, lambda _:True)
    assert len(used)==10 and sum(x[0]=="mousemove" for x in used)==4
print("PASS scope receipt substitutions, real POSIX lock contention, isolated input sequence with desktop stub")
