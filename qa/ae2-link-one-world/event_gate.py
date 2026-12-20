#!/usr/bin/env python3
"""Authorize only the first creation event at the exact checked-out commit."""
import json
import os
from pathlib import Path
import re
import sys

REF = "refs/heads/qa/ae2-local-edge-one-world-live"
REPO = "rjs2333/CraftAI"
LIMIT = 512 * 1024
ZERO = "0" * 40


def admitted(env, event, head):
    return (
        type(event) is dict and bool(re.fullmatch(r"[0-9a-f]{40}", head or "")) and head != ZERO
        and env.get("GITHUB_ACTIONS") == "true" and env.get("GITHUB_REPOSITORY") == REPO
        and env.get("GITHUB_EVENT_NAME") == "push" and env.get("GITHUB_RUN_ATTEMPT") == "1"
        and env.get("GITHUB_REF") == REF and env.get("GITHUB_SHA") == head
        and event.get("ref") == REF and event.get("created") is True and event.get("deleted") is False
        and event.get("before") == ZERO and event.get("after") == head
    )


def unique(pairs):
    d = {}
    for key, value in pairs:
        if key in d:
            raise ValueError("duplicate event key")
        d[key] = value
    return d


def main(args):
    try:
        if len(args) != 2:
            return 1
        file = Path(args[0])
        if not file.is_file() or file.is_symlink() or file.stat().st_size > LIMIT:
            return 1
        with file.open("rb") as inp:
            raw = inp.read(LIMIT + 1)
        if len(raw) > LIMIT:
            return 1
        return 0 if admitted(os.environ, json.loads(raw, object_pairs_hook=unique), args[1]) else 1
    except (OSError, TypeError, ValueError, RecursionError):
        return 1


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
