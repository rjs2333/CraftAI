#!/usr/bin/env python3
"""Synthetic codec controls, never a game or a claim of game execution."""
import json
from pathlib import Path
import tempfile

import native_protocol as n
import protocol as p

SCOPE = p.scope("123", "1", "fixture/local", "0"*40)
CALL = {"id":"mockcall_" + "1"*24, "tool":p.TOOL, "arguments":{"item":p.ITEM,"target":32}}
TOOL_DIGEST = "2"*64


def reject(fn):
    try:
        fn()
    except (ValueError, TypeError):
        return
    raise AssertionError("unexpectedly accepted")


def controls(root):
    original = root / "report.json"
    report = {"result":"pass", "neoforge":"21.1.267", "game_source":n.SOURCE, "call_id":CALL["id"],
              "tool_sha256":TOOL_DIGEST, "workflow_run":"123",
              "observation":{"status":"observed", "quantity":17, "target":32, "shortfall":15},
              "actual_tool_calls":1, "real_model_calls":0, "local_followup_answer":False,
              "verified_native_save":True, "receipt_sha256":"3"*64}
    # Only schema behavior is tested here: the report below is deliberately synthetic.
    original.write_bytes(p.canonical(report))
    packed = n.pack(SCOPE, CALL, TOOL_DIGEST, original)
    assert packed["observation"]["shortfall"] == 15
    assert packed.keys() == {"version","kind","mode","scope","game_source","call_id","tool_sha256",
                             "observation","native_receipt_sha256"}
    path = root / "receipt.json"
    path.write_bytes(p.canonical(packed))
    reply = n.consume(SCOPE,CALL,TOOL_DIGEST,path,p.sha(path.read_bytes()))
    assert reply["used_native_receipt"] is True and reply["shortfall"] == 15

    for field, bad in [("neoforge","21.1.268"), ("call_id","mockcall_"+"4"*24),
                       ("game_source","synthetic-fixture-only"), ("workflow_run","124"),
                       ("tool_sha256","5"*64), ("verified_native_save",False),
                       ("local_followup_answer",True), ("real_model_calls",1),
                       ("private_prompt","never"), ("actual_tool_calls",2)]:
        original.write_bytes(p.canonical(report | {field:bad}))
        reject(lambda:n.pack(SCOPE,CALL,TOOL_DIGEST,original))
    reject(lambda:n.consume(SCOPE | {"run":"124"},CALL,TOOL_DIGEST,path,p.sha(path.read_bytes())))
    reject(lambda:n.consume(SCOPE,CALL,TOOL_DIGEST,path,"0"*64))
    path.write_bytes(p.canonical(packed | {"game_source":"synthetic-fixture-only"}))
    reject(lambda:n.consume(SCOPE,CALL,TOOL_DIGEST,path,p.sha(path.read_bytes())))
    print("PASS synthetic codecs: live-marked envelope shape, wrong run/call/version and mock/unknown/raw/extra fields denied")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as td:
        controls(Path(td))
