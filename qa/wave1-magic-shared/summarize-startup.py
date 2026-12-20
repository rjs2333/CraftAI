#!/usr/bin/env python3
"""No raw stdout: report only the fixture's fixed marker categories."""
import re
import sys
from pathlib import Path
log = Path(sys.argv[1])/"shared-client-console.private.log"
stages = set()
failures = set()
if log.is_file() and not log.is_symlink():
    with log.open("rb") as f:
        for line in f:
            for tag in ("ENTRY_ACCEPTED","SHUTDOWN_REQUESTED","SAVE_RECORDED"):
                if f"CRAFTAI_WAVE_{tag}".encode() in line:
                    stages.add(tag.lower())
            m = re.search(rb"CRAFTAI_WAVE_FAILED (client|server|unexpected_program_cut) (startup|world|bind|save|ars_stock|ars_copy_components|ars_denied|occultism_wormhole|occultism_dragon|occultism_unsupported|occultism_missing|occultism_denied|probe_if_absent|probe_bees_absent|probe_bag_lookup)\s*$",line)
            if m:
                failures.add(":".join(p.decode("ascii") for p in m.groups()))
print("DIAG shared_fixture_markers=" + (",".join(sorted(stages)) or "none"))
if failures: print("DIAG shared_fixture_failed=" + ",".join(sorted(failures)))
