#!/usr/bin/env python3
"""Synthetic-only rehearsal; launches separate actor processes with distinct environment allowlists."""
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import tempfile

import protocol as p

COMMIT = "0123456789abcdef" * 2 + "01234567"
CANARY = "mock-key-" + secrets.token_hex(16)
REPO = "fixture/local"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def call(role, directory, *, bad=False, canary=True, extra_env=None, run="91", attempt="1",
         commit=COMMIT, repo=REPO, tool=None, tool_sha=None, receipt=None, receipt_sha=None):
    directory.mkdir(exist_ok=True)
    result = directory / "out.json"
    env = {"LC_ALL":"C.UTF-8"}
    if canary:
        env[p.MODEL_ENV] = CANARY
    if extra_env:
        env.update(extra_env)
    cmd = [sys.executable, "-B", str(Path(p.__file__).resolve()), role, "--run", run,
           "--attempt", attempt, "--repo", repo, "--commit", commit, "--out", str(result)]
    if tool is not None:
        cmd.extend(["--tool", str(tool), "--tool-sha", tool_sha or digest(tool)])
    if receipt is not None:
        cmd.extend(["--receipt", str(receipt), "--receipt-sha", receipt_sha or digest(receipt)])
    proc = subprocess.run(cmd, env=env, cwd=directory, capture_output=True, text=True, timeout=10)
    assert CANARY not in proc.stdout and CANARY not in proc.stderr
    if bad:
        assert proc.returncode != 0 and proc.stderr.startswith("REJECTED"), proc
    else:
        assert proc.returncode == 0 and proc.stdout.strip() == digest(result), proc
        assert CANARY not in result.read_text()
    return result


def fabricate(path, obj):
    path.write_bytes(p.canonical(obj))
    return path


def run_tests(tmp):
    t = call("issue", tmp / "first")
    try_once = digest(t)
    call("issue", tmp / "first", bad=True)
    assert digest(t) == try_once
    bad = call("issue", tmp / "no-key-model", bad=True, canary=False)
    assert not bad.exists()
    bad = call("issue", tmp / "real-env", bad=True, extra_env={"OPENAI_API_KEY":"inert-probe"})
    assert not bad.exists()
    bad = call("issue", tmp / "github-rerun", bad=True, attempt="2")
    assert not bad.exists()
    print("PASS first role mock-only credential, one-shot and no GitHub rerun")

    receipt = call("mock-game", tmp / "middle", canary=False, tool=t)
    call("mock-game", tmp / "middle", bad=True, canary=False, tool=t)
    for key in p.DENIED_GAME_ENV:
        bad = call("mock-game", tmp / ("middle-key-" + key), bad=True,
                   canary=False, extra_env={key:"inert-probe"}, tool=t)
        assert not bad.exists()
    a = call("consume", tmp / "last", tool=t, receipt=receipt)
    answer = json.loads(a.read_text())
    assert answer["shortfall"] == json.loads(receipt.read_text())["observation"]["shortfall"]
    assert answer["used_receipt"] and answer["attempted_requests"] == 1
    assert answer["receipt_sha256"] == digest(receipt)
    assert answer["tool_sha256"] == digest(t)
    assert answer["call_id"] == json.loads(t.read_text())["call"]["id"]
    call("consume", tmp / "last", bad=True, tool=t, receipt=receipt)
    print("PASS three isolated actor subprocesses, middle credential rejection, same call adopted exactly once")

    for label, fields in (
        ("hash", {"tool_sha":"0" * 64}),
        ("receipt-hash", {"receipt_sha":"1" * 64}),
        ("run", {"run":"92"}), ("attempt", {"attempt":"2"}),
        ("sha", {"commit":"0" * 40}), ("repo", {"repo":"rjs2333/CraftAI"}),
    ):
        bad = call("consume", tmp / ("mismatch-" + label), bad=True, tool=t, receipt=receipt, **fields)
        assert not bad.exists()
    obj = json.loads(t.read_text())
    obj["backend"] = "mock-secondary"
    bad_route = fabricate(tmp / "fallback.json", obj)
    bad = call("mock-game", tmp / "no-fallback", bad=True, canary=False, tool=bad_route)
    assert not bad.exists()
    obj = json.loads(t.read_text())
    obj["call"]["arguments"]["target"] = True
    bad_arg = fabricate(tmp / "bool-target.json", obj)
    assert not call("mock-game", tmp / "no-bool", bad=True, canary=False, tool=bad_arg).exists()
    obj["call"]["arguments"] = {"item":"minecraft:gold_ingot","target":32}
    wrong_item = fabricate(tmp / "gold-target.json", obj)
    assert not call("mock-game", tmp / "no-other-item", bad=True, canary=False, tool=wrong_item).exists()
    obj["call"]["arguments"] = {"item":p.ITEM,"target":32,"lua":"arbitrary"}
    inject = fabricate(tmp / "extra-field.json", obj)
    assert not call("mock-game", tmp / "no-script", bad=True, canary=False, tool=inject).exists()
    print("PASS wrong artifact hash, run/ref/repo/attempt, fallback, bool-as-int, arbitrary item or argument denied")

    for label, edit in (
        ("call-id", lambda obj: obj.update(call_id="mockcall_" + "0" * 24)),
        ("parent-sha", lambda obj: obj.update(tool_sha256="0" * 64)),
        ("old-live", lambda obj: obj.update(game_source="historical-real-game")),
        ("unknown", lambda obj: obj["observation"].update(status="unknown")),
        ("count", lambda obj: obj["observation"].update(shortfall=99)),
        ("raw", lambda obj: obj["observation"].update(raw_dialogue="not authorized")),
    ):
        obj = json.loads(receipt.read_text())
        edit(obj)
        changed = fabricate(tmp / (label + ".json"), obj)
        assert not call("consume", tmp / label, bad=True, tool=t, receipt=changed).exists()
    noncanon = tmp / "noncanon.json"
    noncanon.write_text(json.dumps(json.loads(receipt.read_text()), indent=2))
    assert not call("consume", tmp / "no-parse-ambiguity", bad=True, tool=t, receipt=noncanon).exists()
    dup = tmp / "dupe.json"
    dup.write_bytes(receipt.read_bytes().replace(b'"scope":', b'"scope":{},"scope":', 1))
    assert not call("consume", tmp / "no-duplicate-field", bad=True, tool=t, receipt=dup).exists()
    assert not call("consume", tmp / "no-bad-receipt-hash", bad=True, tool=t, receipt=receipt,
                    receipt_sha="f" * 64).exists()
    print("PASS forged call/source/counters, raw dialogue, historical-game substitution and ambiguous JSON denied")

    expected = p.estimate("0.01", "1.00", "2.00", 1100, 1300, 96, "0.001", "0.001")
    assert expected["fits_stated_budget"] and expected["upper_cost_cny"] == "0.004"
    no_money = p.estimate("0.003", "1.00", "2.00", 1100, 1300, 96, "0.001", "0.001")
    assert not no_money["fits_stated_budget"]
    try:
        p.estimate("NaN", "1", "2", 1100, 1300, 96, "0", "0.001")
    except ValueError:
        pass
    else:
        raise AssertionError("invalid unknown budget incorrectly approved")
    print("PASS two-request budget with per-request round-up and insufficient/unknown fail-closed")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        run_tests(Path(directory))
