"""Use only an already-authorized, brand-new disposable no-secret Xvfb runner. No fallback or CI."""
import hashlib
from pathlib import Path
import re
import sys

BASE=Path(__file__).resolve().parent.parent/"enrichment-owner-profile"/"run_review_display.py"
PIN="af801c83a544dd82d3549e78a809bacf321726cb9b796170c1f5835eae8dd894"
WITNESS="1e796820084c222fcea6714c2561d06a8f7f671b06c63f760ebadb0cc33ff61e"

def supervisor_source():
    raw=BASE.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=PIN: raise ValueError("unexpected_bound_supervisor")
    x=raw.decode("utf-8")
    for a,b in {
        "from drive_plan import":"from driver import",
        "owner-native-profile-r1":"blind-local-sdk-r1",
        "CRAFTAI_OWNER_PROFILE_GATE":"CRAFTAI_BLIND_LOCAL_FIXTURE_GATE",
        "enrichment_owner_profile_witness":"enrichment_blind_local_fixture",
        "craftai.live.owner_profile_witness.explicit":"craftai.live.blind_local_fixture.explicit",
        "craftai-owner-profile-observation-witness.jar":"craftai-blind-local-sdk-witness.jar",
        "9fdeb5a13b5b94b1c4b7d0897946b2665d4eed4f04a230b03793209097c288de":WITNESS,
        '"withdrawal_competing_cause","unconfirmed_competing_cause"':
            '"withdrawal_competing_cause","unconfirmed_competing_cause","blind_site_drift"',
    }.items():
        if a not in x: raise ValueError("unexpected_supervisor_binding")
        x=x.replace(a,b)
    # Preserve approval/withdrawal/SDK stages and admit only the exact scripted phases in fixed diagnostics.
    return x.replace('FIELDS["ui"].add("withdrawal_key_seen")',
                     'FIELDS["ui"].add("withdrawal_key_seen")\nFIELDS["case"].update({"cold","warm","changed"})')

def offline_compile():
    return compile(supervisor_source(),"isolated-blind-sdk-runner","exec")

if __name__=="__main__":
    # No discovery, no provider, no existing user desktop. The unchanged source retains fresh home token, pin, Xvfb and stdin guards.
    try: compiled=offline_compile()
    except Exception: raise SystemExit("FAIL blind_local_launcher_pin") from None
    exec(compiled,globals())
