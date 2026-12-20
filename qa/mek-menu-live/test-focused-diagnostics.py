#!/usr/bin/env python3
"""Failure evidence from a private fake log never prints runtime identities or unknown labels."""
from pathlib import Path
import subprocess
import sys
import tempfile

with tempfile.TemporaryDirectory() as scratch:
    d=Path(scratch)
    log=d/"shared-client-console.private.log"
    log.write_bytes(b"raw output with /example/private/profile\n"
        b"[fixture/INFO]: CRAFTAI_MEK_FOCUS_STEP lua_baseline_verified\n"
        b"[fixture/INFO]: CRAFTAI_MEK_FOCUS_STEP lua_baseline_verified\n"
        b"[fixture/INFO]: CRAFTAI_MEK_FOCUS_STEP native_container_confirmed\n"
        b"[fixture/INFO]: CRAFTAI_MEK_FOCUS_FAILURE client menu_side_button_missing\n"
        b"CRAFTAI_MEK_FOCUS_FAILURE client unverified_private_datum\n"
        b"CRAFTAI_MEK_FOCUS_FAILURE server menu_native_security /example/identity\n"
        b"CRAFTAI_MEK_FOCUS_STEP not_a_real_stage\n")
    r=subprocess.run([sys.executable,"-B",sys.argv[1],str(d)],text=True,capture_output=True,check=True)
    assert r.stderr=="" and r.stdout==("DIAG menu_focused_steps=lua_baseline_verified,native_container_confirmed\n"
                                      "DIAG menu_focused_failure=client:menu_side_button_missing\n")
print("PASS diagnostic bounded fixed phase and reason; unknown or private data dropped")
