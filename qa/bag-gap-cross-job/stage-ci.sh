#!/usr/bin/env bash
# Mock runner-only rehearsal. This is not a secret-bearing job launcher.
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_RUN_ATTEMPT:-}" = 1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
role=${1:?expected issue, mock-game or consume}
runner_hash=$(python3 - "$GITHUB_RUN_ID" "$GITHUB_SHA" <<'PY'
import hashlib, pathlib, re, sys
boot = pathlib.Path("/proc/sys/kernel/random/boot_id").read_text().strip()
if not re.fullmatch(r"[0-9a-f-]{36}", boot):
    raise SystemExit("runner boundary observation unavailable")
print(hashlib.sha256(("craftai/mock-vm/" + "/".join(sys.argv[1:]) + "/" + boot).encode()).hexdigest())
PY
)
args=(--run "$GITHUB_RUN_ID" --attempt "$GITHUB_RUN_ATTEMPT" --repo "$GITHUB_REPOSITORY" --commit "$GITHUB_SHA")
case "$role" in
  issue)
    python3 -B qa/bag-gap-cross-job/test_protocol.py
    mark=(CRAFTAI_MOCK_PRIMARY_KEY="mock-key-$(python3 -c 'import secrets; print(secrets.token_hex(16))')")
    sha=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 "${mark[@]}" python3 -B qa/bag-gap-cross-job/protocol.py issue       "${args[@]}" --out "$RUNNER_TEMP/craftai-tool-out/call.json")
    ;;
  mock-game)
    test -n "${FIRST_RUNNER_HASH:-}"
    test "$runner_hash" != "$FIRST_RUNNER_HASH"
    sha=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 python3 -B qa/bag-gap-cross-job/protocol.py mock-game       "${args[@]}" --tool "$RUNNER_TEMP/craftai-tool-in/call.json" --tool-sha "${TOOL_SHA:?}"       --out "$RUNNER_TEMP/craftai-receipt-out/receipt.json")
    ;;
  consume)
    test -n "${FIRST_RUNNER_HASH:-}"
    test -n "${MIDDLE_RUNNER_HASH:-}"
    test "$FIRST_RUNNER_HASH" != "$MIDDLE_RUNNER_HASH"
    test "$runner_hash" != "$FIRST_RUNNER_HASH"
    test "$runner_hash" != "$MIDDLE_RUNNER_HASH"
    mark=(CRAFTAI_MOCK_PRIMARY_KEY="mock-key-$(python3 -c 'import secrets; print(secrets.token_hex(16))')")
    sha=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 "${mark[@]}" python3 -B qa/bag-gap-cross-job/protocol.py consume       "${args[@]}" --tool "$RUNNER_TEMP/craftai-tool-in/call.json" --tool-sha "${TOOL_SHA:?}"       --receipt "$RUNNER_TEMP/craftai-receipt-in/receipt.json" --receipt-sha "${RECEIPT_SHA:?}"       --out "$RUNNER_TEMP/craftai-answer-out/answer.json")
    python3 - "$RUNNER_TEMP/craftai-answer-out/answer.json" <<'PY'
import json, pathlib, sys
x = json.loads(pathlib.Path(sys.argv[1]).read_bytes())
assert x["mode"] == "mock-rehearsal" and x["backend"] == "mock-primary" and x["used_receipt"] is True
print(json.dumps({"result": "pass", "runner_boot_markers_distinct": 3, "mock_primary_rounds": 2,
                  "real_model_requests": 0, "real_game_started": False, "same_run_call_and_receipt_digest": True,
                  "observed_shortfall_from_mock_game": x["shortfall"]}))
PY
    ;;
  *) exit 2 ;;
esac
[[ "$sha" =~ ^[0-9a-f]{64}$ && "$runner_hash" =~ ^[0-9a-f]{64}$ ]]
printf 'object_sha=%s\nrunner_mark=%s\n' "$sha" "$runner_hash" >> "$GITHUB_OUTPUT"
