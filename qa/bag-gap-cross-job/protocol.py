#!/usr/bin/env python3
"""Strict artifact-only rehearsal. No HTTP client, real-provider mode or vendor credential reader."""
import argparse
from decimal import Decimal, InvalidOperation, ROUND_UP
import hashlib
import json
import os
from pathlib import Path
import re
import secrets

V = "craftai/bag-gap-handoff/v1"
SYNTHETIC = "mock-rehearsal"
ITEM = "minecraft:iron_ingot"
TARGET = 32
TOOL = "workshop.bag.gap"
MODEL_ENV = "CRAFTAI_MOCK_PRIMARY_KEY"
DENIED_GAME_ENV = (MODEL_ENV, "MINEAI_API_KEY", "MINEAI_ENDPOINTS", "OPENAI_API_KEY", "ANTHROPIC_API_KEY")
LIMIT = 5_000
PHASES = ("issue", "mock-game", "consume")
TOOL_ID = re.compile(r"mockcall_[0-9a-f]{24}")


def need(ok, error):
    if not ok:
        raise ValueError(error)


def pairs(entries):
    obj = dict(entries)
    need(len(obj) == len(entries), "duplicate JSON field")
    return obj


def exact(obj, *keys):
    need(type(obj) is dict and obj.keys() == set(keys), "unexpected artifact fields")


def integer(number, lo, hi):
    return type(number) is int and lo <= number <= hi


def canonical(obj):
    return (json.dumps(obj, ensure_ascii=True, sort_keys=True, separators=(",", ":")) + "\n").encode("ascii")


def sha(data):
    return hashlib.sha256(data).hexdigest()


def actual_digest(value):
    need(type(value) is str and re.fullmatch(r"[0-9a-f]{64}", value), "malformed expected digest")
    return value


def scope(run, attempt, repo, commit):
    need(re.fullmatch(r"[1-9][0-9]{0,19}", run) is not None, "invalid run ID")
    need(attempt == "1", "GitHub reruns do not issue requests")
    need(repo in {"rjs2333/CraftAI", "rjs2333/CraftAI-Test-Lab", "fixture/local"}, "unexpected repository")
    need(re.fullmatch(r"[0-9a-f]{40}", commit) is not None, "invalid reviewed commit")
    return {"run": run, "attempt": 1, "repo": repo, "commit": commit}


def wrapper(role, configured_scope):
    return {"version": V, "mode": SYNTHETIC, "kind": role, "scope": configured_scope}


def common(obj, kind, expected_scope, *fields):
    exact(obj, "version", "mode", "kind", "scope", *fields)
    need(obj["version"] == V and obj["mode"] == SYNTHETIC and obj["kind"] == kind, "wrong artifact kind or mode")
    exact(obj["scope"], "run", "attempt", "repo", "commit")
    need(type(obj["scope"]["attempt"]) is int and obj["scope"] == expected_scope,
         "artifact belongs to another approved workflow or commit")


def tool_result(obj, expected_scope):
    common(obj, "tool-call", expected_scope, "backend", "attempted_requests", "call")
    need(obj["backend"] == "mock-primary" and integer(obj["attempted_requests"], 1, 1),
         "fallback or request count not authorized")
    call = obj["call"]
    exact(call, "id", "tool", "arguments")
    need(type(call["id"]) is str and TOOL_ID.fullmatch(call["id"]), "invalid call identifier")
    exact(call["arguments"], "item", "target")
    need(call["tool"] == TOOL and call["arguments"]["item"] == ITEM and
         integer(call["arguments"]["target"], TARGET, TARGET), "tool or arguments not on the exact allowlist")
    return call


def receipt_result(obj, expected_scope, original_call, tool_digest):
    common(obj, "game-receipt", expected_scope, "call_id", "tool_sha256", "game_source", "observation")
    need(obj["call_id"] == original_call["id"] and actual_digest(obj["tool_sha256"]) == tool_digest,
         "receipt does not bind the original call and digest")
    need(obj["game_source"] == "synthetic-fixture-only", "cannot substitute an old live run")
    observed = obj["observation"]
    exact(observed, "status", "quantity", "target", "shortfall")
    need(observed["status"] == "observed" and integer(observed["target"], TARGET, TARGET)
         and integer(observed["quantity"], 7, 24) and integer(observed["shortfall"], 8, 25)
         and observed["shortfall"] == TARGET - observed["quantity"],
         "unknown or impossible observed counts; do not make another request")
    return observed


def local_mock_key():
    need(not any(name in os.environ for name in DENIED_GAME_ENV if name != MODEL_ENV),
         "real provider credential environment not allowed in this rehearsal")
    value = os.environ.get(MODEL_ENV, "")
    need(re.fullmatch(r"mock-key-[0-9a-f]{32}", value) is not None, "mock-only role requires an inert canary")
    return value.encode("ascii")


def no_key_game():
    need(not any(name in os.environ for name in DENIED_GAME_ENV), "keyless middle role has a forbidden variable")


def load(path, digest):
    expected = actual_digest(digest)
    with os.fdopen(os.open(path, os.O_RDONLY | os.O_NOFOLLOW), "rb") as file:
        data = file.read(LIMIT + 1)
    need(0 < len(data) <= LIMIT and sha(data) == expected, "artifact size or immutable digest mismatch")
    obj = json.loads(data, object_pairs_hook=pairs)
    need(data == canonical(obj), "non-canonical artifact representation")
    return obj


def sealed_write(path, data):
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
    with os.fdopen(fd, "wb") as file:
        file.write(data)
        file.flush()
        os.fsync(file.fileno())


def claim(output, phase, configured_scope):
    # A failed primary attempt consumes the local phase slot too. This is a rehearsal
    # fence; the separate no-rerun rule is required across fresh runner lifetimes.
    output.parent.mkdir(parents=True, exist_ok=True)
    sealed_write(output.parent / (phase + ".once"), canonical(configured_scope))


def stage(role, s, output, tool_file=None, tool_sha=None, receipt_file=None, receipt_sha=None):
    if role == "issue":
        key = local_mock_key()
        claim(output, role, s)
        # This fake 'primary' can only generate this typed call. It has no HTTP transport.
        call = {"id": "mockcall_" + secrets.token_hex(12), "tool": TOOL,
                "arguments": {"item": ITEM, "target": TARGET}}
        result = wrapper("tool-call", s) | {"backend": "mock-primary", "attempted_requests": 1, "call": call}
        tool_result(result, s)
    else:
        if role == "mock-game":
            no_key_game()
            key = b""
        else:
            key = local_mock_key()
        original = load(tool_file, tool_sha)
        call = tool_result(original, s)
        if role == "mock-game":
            claim(output, role, s)
            # No game here: a new count unknown to the first model stand-in.
            quantity = 7 + secrets.randbelow(18)
            result = wrapper("game-receipt", s) | {
                "call_id": call["id"], "tool_sha256": tool_sha, "game_source": "synthetic-fixture-only",
                "observation": {"status": "observed", "quantity": quantity,
                                "target": TARGET, "shortfall": TARGET - quantity}}
            receipt_result(result, s, call, tool_sha)
        else:
            observed = receipt_result(load(receipt_file, receipt_sha), s, call, tool_sha)
            claim(output, role, s)
            # The second stand-in answers only from the accepted receipt, not from a fixture input.
            result = wrapper("answer", s) | {
                "backend": "mock-primary", "attempted_requests": 1,
                "call_id": call["id"], "tool_sha256": tool_sha, "receipt_sha256": receipt_sha,
                "used_receipt": True, "shortfall": observed["shortfall"]}
    payload = canonical(result)
    need(len(payload) <= LIMIT and (not key or key not in payload), "canary or oversized output")
    sealed_write(output, payload)
    return sha(payload)


def estimate(remaining, input_rate, output_rate, max_input1, max_input2, max_output, minimum, quantum):
    decimals = [Decimal(v) for v in (remaining, input_rate, output_rate, minimum, quantum)]
    need(all(x.is_finite() and 0 <= x <= 1_000_000 for x in decimals), "invalid or unconfirmed tariff / budget")
    funds, incoming, outgoing, min_bill, increment = decimals
    need(Decimal("0.000001") <= increment <= 1, "missing billing-rounding bound")
    need(all(integer(n, 1, 10_000) for n in (max_input1, max_input2, max_output)), "missing hard token cap")
    bounds = [max(min_bill, (incoming * n + outgoing * max_output) / 1_000_000)
              for n in (max_input1, max_input2)]
    ceiling = sum((cost / increment).to_integral_value(rounding=ROUND_UP) * increment for cost in bounds)
    return {"currency": "CNY", "primary_requests_max": 2, "upper_cost_cny": str(ceiling),
            "remaining_approved_cny": str(funds), "fits_stated_budget": ceiling <= funds,
            "note": "Calculation only; operator must verify current tariff, scenario approval and provider limits."}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="role", required=True)
    for phase in PHASES:
        q = sub.add_parser(phase)
        for flag in ("run", "attempt", "repo", "commit"):
            q.add_argument("--" + flag, required=True)
        q.add_argument("--out", type=Path, required=True)
        if phase != "issue":
            q.add_argument("--tool", type=Path, required=True)
            q.add_argument("--tool-sha", required=True)
        if phase == "consume":
            q.add_argument("--receipt", type=Path, required=True)
            q.add_argument("--receipt-sha", required=True)
    budget = sub.add_parser("budget")
    budget.add_argument("--remaining", required=True)
    budget.add_argument("--input-cny-per-million", required=True)
    budget.add_argument("--output-cny-per-million", required=True)
    budget.add_argument("--turn1-input-max", type=int, required=True)
    budget.add_argument("--turn2-input-max", type=int, required=True)
    budget.add_argument("--output-max-each", type=int, required=True)
    budget.add_argument("--per-request-minimum", required=True)
    budget.add_argument("--billing-quantum", required=True)
    args = p.parse_args()
    if args.role == "budget":
        projected = estimate(args.remaining, args.input_cny_per_million, args.output_cny_per_million,
                             args.turn1_input_max, args.turn2_input_max, args.output_max_each,
                             args.per_request_minimum, args.billing_quantum)
        print(json.dumps(projected))
        if not projected["fits_stated_budget"]:
            raise SystemExit(2)
        return
    s = scope(args.run, args.attempt, args.repo, args.commit)
    print(stage(args.role, s, args.out, getattr(args, "tool", None), getattr(args, "tool_sha", None),
                getattr(args, "receipt", None), getattr(args, "receipt_sha", None)))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, InvalidOperation, TypeError, RecursionError) as error:
        # Artifact values and mock keys are never echoed, even on a parsing failure.
        # Print class only to avoid leaking a foreign input; negative tests assert stopped outputs instead.
        raise SystemExit("REJECTED " + type(error).__name__) from None
