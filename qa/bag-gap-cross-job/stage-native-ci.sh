#!/usr/bin/env bash
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_RUN_ATTEMPT:-}" = 1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
role=${1:?expected native-game or consume-native}
runner_hash=$(python3 - "$GITHUB_RUN_ID" "$GITHUB_SHA" <<'PY'
import hashlib, pathlib, re, sys
boot=pathlib.Path("/proc/sys/kernel/random/boot_id").read_text().strip()
assert re.fullmatch(r"[0-9a-f-]{36}", boot)
print(hashlib.sha256(("craftai/mock-vm/" + "/".join(sys.argv[1:]) + "/" + boot).encode()).hexdigest())
PY
)
test -n "${FIRST_RUNNER_HASH:-}" && test "$runner_hash" != "$FIRST_RUNNER_HASH"
base=(--run "$GITHUB_RUN_ID" --attempt "$GITHUB_RUN_ATTEMPT" --repo "$GITHUB_REPOSITORY" --commit "$GITHUB_SHA"
      --tool "$RUNNER_TEMP/craftai-tool-in/call.json" --tool-sha "${TOOL_SHA:?}")
for name in CRAFTAI_MOCK_PRIMARY_KEY MINEAI_API_KEY MINEAI_ENDPOINTS OPENAI_API_KEY ANTHROPIC_API_KEY; do
  if [[ -v "$name" ]]; then
    printf 'A provider credential environment variable was unexpectedly mapped; stopping.\n' >&2
    exit 2
  fi
done
case "$role" in
  native-game)
    call=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 python3 -B qa/bag-gap-cross-job/native_protocol.py validate-call "${base[@]}")
    [[ "$call" =~ ^mockcall_[0-9a-f]{24}$ ]]
    test ! -e "$RUNNER_TEMP/craftai-native-game-result.json"
    env -i PATH="$PATH" LC_ALL=C.UTF-8 GITHUB_ACTIONS=true \
      JAVA_HOME_21_X64="$JAVA_HOME_21_X64" JAVA_HOME_25_X64="$JAVA_HOME_25_X64" \
      RUNNER_TEMP="$RUNNER_TEMP" GITHUB_RUN_ID="$GITHUB_RUN_ID" GITHUB_SHA="$GITHUB_SHA" \
      GITHUB_REPOSITORY="$GITHUB_REPOSITORY" \
      BOUND_CALL_FILE="$RUNNER_TEMP/craftai-tool-in/call.json" BOUND_CALL_SHA="$TOOL_SHA" BOUND_CALL_ID="$call" \
      NATIVE_GAME_RESULT_FILE="$RUNNER_TEMP/craftai-native-game-result.json" bash qa/bag-gap/run-ci.sh
    sha=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 python3 -B qa/bag-gap-cross-job/native_protocol.py seal-native \
      "${base[@]}" --report "$RUNNER_TEMP/craftai-native-game-result.json" --out "$RUNNER_TEMP/craftai-receipt-out/receipt.json")
    printf 'PASS one authorized native bag-gap; independent world save and same artifact binding verified. No local model answer.\n'
    ;;
  consume-native)
    test -n "${MIDDLE_RUNNER_HASH:-}"
    test "$FIRST_RUNNER_HASH" != "$MIDDLE_RUNNER_HASH" && test "$runner_hash" != "$MIDDLE_RUNNER_HASH"
    mark=(CRAFTAI_MOCK_PRIMARY_KEY="mock-key-$(python3 -c 'import secrets; print(secrets.token_hex(16))')")
    sha=$(env -i PATH="$PATH" LC_ALL=C.UTF-8 "${mark[@]}" python3 -B qa/bag-gap-cross-job/native_protocol.py consume-native \
      "${base[@]}" --receipt "$RUNNER_TEMP/craftai-receipt-in/receipt.json" --receipt-sha "${RECEIPT_SHA:?}" \
      --out "$RUNNER_TEMP/craftai-answer-out/answer.json")
    python3 - "$RUNNER_TEMP/craftai-answer-out/answer.json" <<'PY'
import json, pathlib, sys
x = json.loads(pathlib.Path(sys.argv[1]).read_bytes())
assert x["mode"] == "mock-rehearsal" and x["backend"] == "mock-primary" and x["used_native_receipt"] is True
print(json.dumps({"result":"pass", "runner_boot_markers_distinct":3, "mock_primary_rounds":2,
                  "real_model_requests":0, "verified_fresh_game_receipt":True, "verified_game_save":True,
                  "same_run_call_and_receipt_digest":True, "shortfall_from_real_game":x["shortfall"]}))
PY
    ;;
  *) exit 2 ;;
esac
[[ "$sha" =~ ^[0-9a-f]{64}$ && "$runner_hash" =~ ^[0-9a-f]{64}$ ]]
printf 'object_sha=%s\nrunner_mark=%s\n' "$sha" "$runner_hash" >> "$GITHUB_OUTPUT"
