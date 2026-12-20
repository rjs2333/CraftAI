#!/usr/bin/env python3
"""Expose only fixed witness markers, even on failed client launch."""
from pathlib import Path
import re
import sys

try:
    p = Path(sys.argv[1])
    seen = set()
    bad_tiles = set()
    if p.is_file() and not p.is_symlink():
        with p.open("rb") as f:
            for line in f:
                m = re.search(rb"CRAFTAI_WIRING (entry|fresh_saves_absent|fresh_saves_precreated_empty|world_requested|native_blocks_placed|window_started|save_recorded|shutdown_requested|failed_(?:boot|world|setup|ports|window|save)_(?:entry_flags|fresh_private_directory|wrong_thin_mods|existing_save|invalid_save_root|existing_server_list|world_timeout|identity_changed|owner_missing|unloaded_layout|place_conflict|place_failed|native_type|recipe_changed|wrong_stock_inputs|energy_nonzero_start|port_or_binding_lost|cable_capability|precharge_failed|isolated_sources|invalid_rod_backing|isolated_backing_connected|isolated_backing_energized|materials_not_accepted|wrong_output_or_count|barrel_refused|stale_inventory|walking_access|clock_exceeded|unexpected))\s*$",line)
                if m: seen.add(m[1].decode("ascii"))
                t = re.search(rb"CRAFTAI_WIRING_TILE (surface|trench|wrong_face) (-?[0-9]{1,2}) (-?[0-9]{1,2}) (-?[0-9]{1,2}) (cell|rod|orb|cable|barrel|other_entity) (air|cell|rod|orb|cable|barrel|other_block) (no_entity|cell|rod|orb|cable|barrel|other_entity)\s*$",line)
                if t: bad_tiles.add(":".join(value.decode("ascii") for value in t.groups()))
    print("DIAG wiring=" + (",".join(sorted(seen)) or "no_fixture_marker"))
    for evidence in sorted(bad_tiles): print("DIAG tile_relative=" + evidence)
except Exception:
    print("DIAG wiring=unavailable")
