#!/usr/bin/env python3
"""Only bounded fixed categories from the private client console; never print raw lines."""
from pathlib import Path
import re
import sys

STAGES=frozenset(b'''lua_baseline_verified native_container_confirmed item_tab_selected
native_one_face_changed native_one_face_restored native_container_closed lua_scope_denied'''.split())
REASONS=frozenset(b'''menu_initial_visibility menu_native_direction menu_native_side_targets
menu_cannot_change_in_one_click menu_transition_timeout menu_owner_no_longer_visible
menu_wrong_scope menu_unauthorized_or_rebound menu_native_security menu_wrong_server_container
menu_early_mutation menu_selection_mutated_machine menu_extra_face_or_resource_changed menu_invalid_restore
menu_close_mutated_machine menu_client_context menu_client_not_clean menu_native_use_failed
menu_client_container_mismatch menu_side_tab_missing menu_target_resource_unobservable menu_wrong_resource_selection
menu_side_window_missing menu_resource_changed menu_side_button_missing menu_widget_click_rejected
menu_ack_container_changed menu_mutated_inventory menu_bad_policy_epoch menu_wrong_initial_mode
menu_policy_link menu_policy_size menu_policy_missing case_timeout dispatcher_timeout_or_binding_lost
receipt_race_or_duplicate client_body_not_visible mutated_inventory_or_stale_receipt mutated_inventory
case_policy_gate mek_wrong_status mek_wrong_ticket mek_read_mutated_machine mek_native_receipt_mismatch
mek_denial_leaked mek_fixture_identity_changed mek_wrong_native_facing mek_changed_before_read
mek_wrong_principal mek_wrong_world mek_fixture_placement mek_fixture_space mek_fixture_placement_not_visible
mek_default_item_not_applied_to_entity mek_original_enrich unclassified'''.split())
BOUND=2*1024*1024
END=re.compile(rb"(?:^| )CRAFTAI_MEK_FOCUS_(STEP|FAILURE) ([a-z_: ]{1,120})\r?$")

def summarize(log):
    seen=[];fail=set()
    if log.is_file() and not log.is_symlink():
        with log.open("rb") as f:
            f.seek(max(0,log.stat().st_size-BOUND))
            data=f.read(BOUND)
        for line in data.splitlines():
            if len(line)>1024: continue
            m=END.search(line)
            if m:
                k,v=m.groups()
                if k==b"STEP" and v in STAGES and v not in seen: seen.append(v)
                if k==b"FAILURE":
                    terms=v.split()
                    if len(terms)==2 and terms[0] in (b"client",b"server") and terms[1] in REASONS:
                        fail.add(b":".join(terms))
    print("DIAG menu_focused_steps="+(b",".join(seen).decode("ascii") or "none"))
    if fail: print("DIAG menu_focused_failure="+b",".join(sorted(fail)).decode("ascii"))

if __name__=="__main__":
    try:
        summarize(Path(sys.argv[1])/"shared-client-console.private.log")
    except Exception:
        print("DIAG menu_focused_steps=unavailable")
