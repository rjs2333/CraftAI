#!/usr/bin/env python3
"""Independent file readback of the native tool result and saved survival inventory."""
import hashlib
import io
import json
from pathlib import Path
import re
import struct
import sys
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "mekanism"))
from verify_save import nbt, need, not_locked, unique_json

IRON = "minecraft:iron_ingot"


def read_ledger(world, body):
    candidates = list(world.glob(f"craftai-bag-*-{body}.bin"))
    need(len(candidates) == 1 and not candidates[0].is_symlink() and candidates[0].stat().st_size < 8192,
         "exact workshop bag snapshot missing")
    stream = io.BytesIO(candidates[0].read_bytes())

    def num(fmt):
        return struct.unpack(">" + fmt, stream.read(struct.calcsize(">" + fmt)))[0]

    def string():
        return stream.read(num("H")).decode("ascii")

    need(num("I") == 0x43414231, "wrong live bag format")
    owner = uuid.UUID(string())
    need(uuid.UUID(string()) == body and owner != body, "defective bag principal binding")
    tick = num("q")
    count = num("B")
    need(count == 1 and string() == IRON, "measured other than one isolated main-inventory item")
    quantity = num("q")
    need(not stream.read(1), "unexpected live bag snapshot suffix")
    return owner, tick, quantity


def proof(game, run, bound=None):
    need(re.fullmatch(r"[0-9a-f]{16}", run), "wrong test identity")
    evidence = game / "craftai-bag-gap.jsonl"
    need(evidence.is_file() and not evidence.is_symlink() and evidence.stat().st_size < 24_000,
         "bounded chain evidence unavailable")
    raw = evidence.read_bytes()
    rows = [json.loads(line, object_pairs_hook=unique_json) for line in raw.splitlines()]
    if bad := next((entry["receipt"] for entry in rows if entry["type"] == "unknown"), None):
        allowed = {"client", "server", "loop", "unexpected_cut",
                   "IllegalStateException", "IllegalArgumentException", "NullPointerException",
                   "NoSuchFileException", "UnsupportedOperationException", "AssertionError",
                   "server_tick_budget", "loop_time_bound", "native_turn_failed",
                   "wrong_real_api_call", "native_loop_ended_without_exact_gamechain",
                   "substitute_second_turn_did_not_use_tool_result", "unexpected_tool_finish",
                   "unexpected_tool_start", "receipt_answer_or_stock_mismatch",
                   "first request already had stock evidence or lacked the task",
                   "next request did not carry exactly the original tool reply",
                   "next request lacked fresh bag-gap receipt",
                   "second turn received an ambiguous or impossible observation"}
        diagnostic = {k:bad[k] for k in ("phase","kind","code") if bad.get(k) in allowed}
        seen = [entry["type"] for entry in rows if entry["type"] in {
            "launch","private_stage","blind_prompt","tool_started","tool_api","tool_finished","substitute_used","saved"}]
        raise ValueError("blind real-game chain failed: " + json.dumps({"reason":diagnostic, "seen":seen}))
    # MineAI 0.1.4 SerialCalls.finish emits finished(result), then each
    # native called(...) trace, then advances/settles before the next model request.
    kinds = ["launch", "private_stage", "blind_prompt"]
    if bound is not None:
        kinds.append("bound_first_job")
    kinds.extend(["tool_started", "tool_finished", "tool_api",
                  "substitute_used" if bound is None else "captured_for_other_runner", "saved"])
    found_kinds = [entry["type"] for entry in rows]
    need(found_kinds == kinds, "partial/misordered real-game tool chain: " + str(
        [kind for kind in found_kinds if kind in kinds]))
    receipts = {row["type"]: row["receipt"] for row in rows}
    launch, staged, prompt, started, finished, exact, saved = (receipts[key] for key in
        ("launch", "private_stage", "blind_prompt", "tool_started", "tool_finished", "tool_api", "saved"))
    call = "bag-gap-tool-1" if bound is None else bound["id"]
    if bound is not None:
        need(receipts["bound_first_job"] == bound | {"exact_read_only_tool":"workshop.bag.gap"},
             "game did not receive the original first-job artifact")
    result = receipts["substitute_used" if bound is None else "captured_for_other_runner"]
    name = "craftai-bag-gap-" + run
    need(launch == {"run":run, "world":name, "version":"21.1.267"} and saved["world"] == name,
         "not an exact isolated .267 game")
    need(prompt == {"target":32, "started_without_tool_reply":True} and
         started == {"id":call, "actual_client_dispatch":True} and
         exact == {"id":call, "api":"workshop.bag.gap", "from_native_program":True} and
         finished == {"id":call, "actual_client_receipt":True}, "wrong actual native tool sequence")
    body = uuid.UUID(staged["mineai_body"])
    need(body == uuid.UUID(saved["body"]), "tool case moved to another body")
    check = result["receipt"]
    quantity = staged["bag_main"]
    need(7 <= quantity <= 24 and check["quantity"] == saved["count"] == quantity and check["target"] == 32
         and check["shortfall"] == 32 - quantity and check["tick"] >= staged["staged_tick"] and
         staged["excluded_offhand"] == saved["offhand"] == 5 and
         staged["excluded_owner"] == saved["owner_distractor"] == 64,
         "model result differs from independent staging and live readback")
    if bound is None:
        need(result["requests"] == 2 and result["programs"] == result["exact_api_calls"] == 1
             and result["model_answer"] == f"Need {32 - quantity} more iron ingots." and result["id"] == call,
             "second request did not use the original tool reply")
    else:
        need(result["id"] == bound["id"] and result["tool_sha256"] == bound["tool_sha256"]
             and result["workflow_run"] == bound["workflow_run"]
             and result["exact_api_calls"] == 1 and result["local_followup_answer"] is False,
             "middle job failed to capture without an answer")
    need(result["real_model_calls"] == saved["real_model_calls"] == 0, "unexpected real model")
    world = game / "saves" / name
    need([p.name for p in world.parent.iterdir()] == [name] and not_locked(world / "session.lock"),
         "not the sole, cleanly closed isolated save")
    owner, tick, ledger_quantity = read_ledger(world, body)
    need(tick == check["tick"] and ledger_quantity == check["quantity"], "tool did not persist the fresh observation")
    level = nbt(world / "level.dat")["Data"]
    player = nbt(world / "playerdata" / f"{body}.dat")
    player_uuid = uuid.UUID(bytes=struct.pack(">4i", *player["UUID"]))
    need(player_uuid == body and player["playerGameType"] == level["GameType"] == 0
         and level["LevelName"] == name and not level["allowCommands"] and
         player["Dimension"] == "minecraft:overworld" and owner != player_uuid, "wrong native saved player/world")
    main = sum(row["count"] for row in player["Inventory"] if row["id"] == IRON and 0 <= row["Slot"] < 36)
    offhand = sum(row["count"] for row in player["Inventory"] if row["id"] == IRON and row["Slot"] == -106)
    need(main == quantity and offhand == 5 and not_locked(world / "session.lock"),
         "independent native NBT contradicts main/offhand distinction")
    if bound is not None:
        # Only the downstream binding, counts, and a commitment to raw private game
        # receipts. World names, UUIDs, game ticks, prompts and transcript do not leave.
        return {"result":"pass", "neoforge":"21.1.267", "game_source":"verified-keyless-native-.267",
                "call_id":call, "tool_sha256":bound["tool_sha256"], "workflow_run":bound["workflow_run"],
                "observation":{"status":"observed", "quantity":main, "target":32, "shortfall":32 - main},
                "actual_tool_calls":1, "real_model_calls":0, "local_followup_answer":False,
                "verified_native_save":True, "receipt_sha256":hashlib.sha256(raw).hexdigest()}
    return {"result":"pass", "neoforge":"21.1.267", "actual_sdk_tool":"workshop.bag.gap",
            "substitute_model_requests":2,"real_model_calls":0,
            "actual_tool_calls":result["exact_api_calls"],"model_received_fresh_tool_result":True,
            "target":32,"same_companion_saved_main":main,"offhand_excluded":offhand,"shortfall":32 - main,
            "actual_receipts":len(rows),"receipt_sha256":hashlib.sha256(raw).hexdigest()}


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("game", type=Path)
    parser.add_argument("run")
    parser.add_argument("--call-id")
    parser.add_argument("--tool-sha")
    parser.add_argument("--workflow-run")
    arg = parser.parse_args()
    bound = None
    if arg.call_id or arg.tool_sha or arg.workflow_run:
        need(re.fullmatch(r"mockcall_[0-9a-f]{24}", arg.call_id or "") and
             re.fullmatch(r"[0-9a-f]{64}", arg.tool_sha or "") and
             re.fullmatch(r"[1-9][0-9]{0,19}", arg.workflow_run or ""), "malformed capture binding")
        bound = {"id":arg.call_id,"tool_sha256":arg.tool_sha,"workflow_run":arg.workflow_run}
    print(json.dumps(proof(arg.game.resolve(strict=True), arg.run, bound), indent=2))
