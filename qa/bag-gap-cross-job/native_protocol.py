#!/usr/bin/env python3
"""Native middle job adapter. First and last roles remain deterministic mocks; no model transport."""
import argparse
import json
import os
from pathlib import Path

import protocol as p

SOURCE = "verified-keyless-native-.267"


def same_job_tool(s, file, expected):
    return p.tool_result(p.load(file, expected), s)


def native_observation(value):
    p.exact(value, "status", "quantity", "target", "shortfall")
    p.need(value["status"] == "observed" and p.integer(value["quantity"], 7, 24)
           and p.integer(value["target"], 32, 32) and p.integer(value["shortfall"], 8, 25)
           and value["shortfall"] + value["quantity"] == 32, "native fresh count or gap mismatch")
    return value


def pack(s, call, tool_sha, report_path):
    with os.fdopen(os.open(report_path, os.O_RDONLY | os.O_NOFOLLOW), "rb") as f:
        raw = f.read(p.LIMIT + 1)
    p.need(0 < len(raw) <= p.LIMIT, "missing native verified summary")
    report = json.loads(raw, object_pairs_hook=p.pairs)
    p.exact(report, "result", "neoforge", "game_source", "call_id", "tool_sha256", "workflow_run",
            "observation", "actual_tool_calls", "real_model_calls", "local_followup_answer",
            "verified_native_save", "receipt_sha256")
    p.need(report["result"] == "pass" and report["neoforge"] == "21.1.267" and report["game_source"] == SOURCE
           and report["call_id"] == call["id"] and p.actual_digest(report["tool_sha256"]) == tool_sha
           and report["workflow_run"] == s["run"] and p.integer(report["actual_tool_calls"], 1, 1)
           and p.integer(report["real_model_calls"], 0, 0) and report["local_followup_answer"] is False
           and report["verified_native_save"] is True, "native game did not verify exact call and save")
    return p.wrapper("native-game-receipt", s) | {
        "game_source": SOURCE, "call_id": call["id"], "tool_sha256": tool_sha,
        "observation": native_observation(report["observation"]),
        "native_receipt_sha256": p.actual_digest(report["receipt_sha256"]),
    }


def consume(s, call, tool_sha, receipt_file, receipt_sha):
    upstream = p.load(receipt_file, receipt_sha)
    p.common(upstream, "native-game-receipt", s, "game_source", "call_id", "tool_sha256",
             "observation", "native_receipt_sha256")
    p.need(upstream["game_source"] == SOURCE and upstream["call_id"] == call["id"]
           and p.actual_digest(upstream["tool_sha256"]) == tool_sha, "another origin or tool-call")
    p.actual_digest(upstream["native_receipt_sha256"])
    observation = native_observation(upstream["observation"])
    return p.wrapper("mock-answer-to-native-receipt", s) | {
        "backend": "mock-primary", "attempted_requests": 1, "call_id": call["id"],
        "tool_sha256": tool_sha, "receipt_sha256": receipt_sha, "used_native_receipt": True,
        "shortfall": observation["shortfall"],
    }


def main():
    a = argparse.ArgumentParser(description=__doc__)
    a.add_argument("role", choices=("validate-call", "seal-native", "consume-native"))
    for name in ("run", "attempt", "repo", "commit", "tool-sha"):
        a.add_argument("--" + name, required=True)
    a.add_argument("--tool", type=Path, required=True)
    a.add_argument("--report", type=Path)
    a.add_argument("--receipt", type=Path)
    a.add_argument("--receipt-sha")
    a.add_argument("--out", type=Path)
    arg = a.parse_args()
    s = p.scope(arg.run, arg.attempt, arg.repo, arg.commit)
    call = same_job_tool(s, arg.tool, arg.tool_sha)
    if arg.role in ("validate-call", "seal-native"):
        p.no_key_game()
    if arg.role == "validate-call":
        print(call["id"])
        return
    p.need(arg.out is not None, "missing bounded output")
    if arg.role == "seal-native":
        p.need(arg.report is not None, "missing independently verified native report")
        result = pack(s, call, arg.tool_sha, arg.report)
        canary = b""
    else:
        p.need(arg.receipt is not None and arg.receipt_sha is not None, "no sealed native receipt")
        canary = p.local_mock_key()
        result = consume(s, call, arg.tool_sha, arg.receipt, arg.receipt_sha)
    p.claim(arg.out, arg.role, s)
    payload = p.canonical(result)
    p.need(len(payload) < p.LIMIT and (not canary or canary not in payload), "unexpected canary or output")
    p.sealed_write(arg.out, payload)
    print(p.sha(payload))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, TypeError, RecursionError) as error:
        raise SystemExit("REJECTED " + type(error).__name__) from None
