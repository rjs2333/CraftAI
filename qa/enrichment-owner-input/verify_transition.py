"""Closed two-world witness contract; no game mode, tokens, coordinates, or raw identities."""
from pathlib import Path
import json
import sys

SCHEMA = "craftai-owner-input-physical-worlds/v1"
# A2 is the same save as A1, on a different actual integrated-server instance.
EXPECTED = [
    ("a1_view_confirm", "A", 1, "key_ui_confirm", "fresh_read", 1, 1, 0),
    ("a1_disconnect", "A", 1, "server_stopping", "lifecycle_closed", 0, 0, 1),
    ("b1_without_owner", "B", 2, "server_started", "withheld", 0, 0, 0),
    ("b1_view_confirm", "B", 2, "key_ui_confirm", "fresh_read", 1, 1, 0),
    ("b1_disconnect", "B", 2, "server_stopping", "lifecycle_closed", 0, 0, 1),
    ("a2_without_owner", "A", 3, "server_started", "withheld", 0, 0, 0),
    ("a2_view_confirm", "A", 3, "key_ui_confirm", "fresh_read", 1, 1, 0),
    ("a2_disconnect", "A", 3, "server_stopping", "lifecycle_closed", 0, 0, 1),
]
KEYS = ("stage", "save", "server_instance", "source", "result", "owner_click", "native_reads", "closed")
SAVE_KEYS = {"same_a_reopened", "distinct_b", "instance_objects_distinct", "same_owner_and_companion_uuid",
             "a_lock_released", "b_lock_released", "a_stock_unchanged", "b_stock_unchanged",
             "active_was_live_before_stop", "actual_tool_dispatcher", "no_fixture_permit", "no_model"}


def validate(doc):
    if type(doc) is not dict or set(doc) != {"schema", "independent_close_check", "events"} or doc["schema"] != SCHEMA:
        return False
    saves, rows = doc["independent_close_check"], doc["events"]
    if (type(saves) is not dict or set(saves) != SAVE_KEYS or any(x is not True for x in saves.values())
            or type(rows) is not list or len(rows) != len(EXPECTED)):
        return False
    for row, expected in zip(rows, EXPECTED):
        if type(row) is not dict or set(row) != set(KEYS) or any(
                type(row[k]) is not type(value) or row[k] != value for k, value in zip(KEYS, expected)):
            return False
    return True


def strict_object(pairs):
    out = dict(pairs)
    if len(out) != len(pairs):
        raise ValueError("duplicate receipt key")
    return out


if __name__ == "__main__":
    ok = False
    try:
        with Path(sys.argv[1]).open("rb") as f:
            raw = f.read(8193)
        ok = len(raw) <= 8192 and validate(json.loads(raw, object_pairs_hook=strict_object))
    except (OSError, ValueError, TypeError, IndexError, RecursionError):
        pass
    print("PASS physical_transition_contract" if ok else "FAIL invalid_physical_transition_receipt")
    sys.exit(0 if ok else 1)
