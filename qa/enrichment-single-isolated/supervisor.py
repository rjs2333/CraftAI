"""Use the previous audited XID/authorization driver inside a true isolated runner only."""
from pathlib import Path
import hashlib
from derive_single import MODE, NAME, rep

BASE=Path(__file__).resolve().parent.parent/"enrichment-owner-profile"/"run_review_display.py"
PIN="af801c83a544dd82d3549e78a809bacf321726cb9b796170c1f5835eae8dd894"
WITNESS="224cb0a323c48b00e3660f32bd4a72b43008ec83324d39d44709bdedeaf3a490"

def source():
    raw=BASE.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=PIN: raise ValueError("wrong_supervisor")
    x=raw.decode("utf-8")
    for a,b in {
        "from drive_plan import":"from driver import",
        "owner-native-profile-r1":"single-native-isolation-r1",
        "CRAFTAI_OWNER_PROFILE_GATE":"CRAFTAI_SINGLE_NATIVE_GATE",
        "enrichment_owner_profile_witness":MODE,
        "craftai.live.owner_profile_witness.explicit":"craftai.live.single_isolated_fixture.explicit",
        "craftai-owner-profile-observation-witness.jar":NAME,
        "9fdeb5a13b5b94b1c4b7d0897946b2665d4eed4f04a230b03793209097c288de":WITNESS,
    }.items():
        if a not in x: raise ValueError("wrong_supervisor_anchor")
        x=x.replace(a,b)
    x=rep(x,'FIELDS["ui"].add("withdrawal_key_seen")',
          'FIELDS["ui"].add("withdrawal_key_seen")\nFIELDS["case"].add("cold")\nFIELDS["fixture"].add("single_wire")')
    x=rep(x,'from closeout import closeout',
          'from closeout import closeout\nfrom safe_tree import root_fd,directory,load')
    a=x.index('def private_token('); z=x.index('def input_closeout(',a)
    x=x[:a]+x[z:]
    a=x.index('        if private_token('); z=x.index('        lines=raw.decode',a)
    x=x[:a]+'''        with root_fd(game) as game_fd:
            with directory(game_fd,"owner-lua-control") as control:
                if load(control,"key.request",64,0o600)!=f"{accepted} withdraw\\n".encode("ascii"):
                    return False
            raw=load(game_fd,"owner-lua-phase.private",4096,0o600)
        if not raw.endswith(b"\\n"): return False
'''+x[z:]
    x=rep(x,'from safe_tree import root_fd,directory,load',
          'from safe_tree import root_fd,directory,load\nfrom close_status import fail_code')
    x=rep(x,'''            if process.wait(timeout=60)!=0:
                report.stage="client_exit"
                return None
        finally: stop_private(process,run,game)
    report.stage="save_readback"
    result=closeout_or_denied(game,run,report.save_progress) if input_closeout(game,accepted[0]) else None
''','''            try:
                code=process.wait(timeout=60)
            except subprocess.TimeoutExpired:
                report.stage="client_wait_timeout"
                return None
            if code!=0:
                report.stage="client_exit"
                return None
        finally:
            try: stop_private(process,run,game)
            except Exception:
                report.stage="cleanup"
                raise
    report.stage="input_ledger"
    if not input_closeout(game,accepted[0]): return None
    report.stage="save_readback"
    result=closeout_or_denied(game,run,report.save_progress)
''')
    x=rep(x,'''        print(report.render())
        raise SystemExit("FAIL owner_native_profile_review")
''','''        raise SystemExit(fail_code(report))
''')
    x=rep(x,'from close_status import fail_code','from close_status import fail_code, NBT_STAGES')
    x=rep(x,'from seam_diag import Report,FIELDS,reconstruct','from seam_diag import Report,FIELDS,SAVE,reconstruct')
    x=rep(x,'FIELDS["fixture"].add("single_wire")','FIELDS["fixture"].add("single_wire")\nSAVE.update(NBT_STAGES)')
    return compile(x,"isolated-single-native-supervisor","exec")


if __name__=="__main__":
    try: compiled=source()
    except Exception: raise SystemExit("FAIL isolated_single_supervisor") from None
    exec(compiled,globals())
