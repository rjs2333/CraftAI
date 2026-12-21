"""Reuse the exact, read-only argument and private-XID guard, with only this fixture's mode."""
import hashlib
import importlib.util
from pathlib import Path

ROOT=Path(__file__).resolve().parent.parent/"enrichment-owner-profile"
OLD="c62e5f6c38c0f76aa170acc7b78d35e538b620745e820088192fa204eb962c67"
MODE=b"-Dcraftai.live.mode=enrichment_blind_local_fixture"
FLAGS=(MODE,b"-Dcraftai.live.blind_local_fixture.explicit=true",b"-Dcraftai.learning.enrichment.owner_input=true",
       b"-Dcraftai.learning.enrichment.lua=true")

def reuse():
    path=ROOT/"drive_plan.py"
    if hashlib.sha256(path.read_bytes()).hexdigest()!=OLD: raise ValueError("unexpected_bound_driver")
    spec=importlib.util.spec_from_file_location("bounded_owner_profile_driver",path)
    if spec is None or spec.loader is None: raise ValueError("missing_bound_driver")
    module=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.MODE=MODE
    module.FLAGS=FLAGS
    return module

m=reuse()
canonical=m.canonical
drive_seam=m.drive_seam
proc_identity=m.proc_identity
stop_private=m.stop_private
window_binder=m.window_binder
child_exact=m.child_exact
