"""Reuse the exact private-window and process provenance binding after changing only mode."""
import hashlib
import importlib.util
from pathlib import Path

ROOT=Path(__file__).resolve().parent.parent/"enrichment-owner-profile"
PIN="c62e5f6c38c0f76aa170acc7b78d35e538b620745e820088192fa204eb962c67"
p=ROOT/"drive_plan.py"
if hashlib.sha256(p.read_bytes()).hexdigest()!=PIN: raise ValueError("wrong_driver")
spec=importlib.util.spec_from_file_location("single_isolated_window_binder",p)
m=importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
m.MODE=b"-Dcraftai.live.mode=enrichment_single_isolated_fixture"
m.FLAGS=(m.MODE,b"-Dcraftai.live.single_isolated_fixture.explicit=true",b"-Dcraftai.learning.enrichment.owner_input=true",
       b"-Dcraftai.learning.enrichment.lua=true")
canonical,drive_seam,proc_identity,stop_private,window_binder=m.canonical,m.drive_seam,m.proc_identity,m.stop_private,m.window_binder
