#!/usr/bin/env bash
# Exercise real Bash exit behavior before any external setup. All event/runner inputs are synthetic.
set -euo pipefail
umask 077
qa=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=$(cd "$qa/../.." && pwd -P)
head=$(git -C "$root" rev-parse HEAD)
runner=$(mktemp -d)
trap 'rm -rf -- "$runner"' EXIT
mkdir -p "$runner/bin" "$runner/craftai-workshop-268.stub/stage/game" "$runner/jdk/bin"
home="$runner/craftai-workshop-268.stub"
game="$home/stage/game"
mkdir -p "$home/hmc" "$home/inputs/mc/versions/neoforge-21.1.268"
printf 'synthetic only\n' >"$home/hmc/config.properties"
profile="$home/inputs/mc/versions/neoforge-21.1.268/neoforge-21.1.268.json"
printf '{}\n' >"$profile"
canary="$runner/reached_forbidden_command"
for cmd in curl timeout java xvfb-run env; do
    cat >"$runner/bin/$cmd" <<'SPY'
#!/bin/bash
printf 'called unexpectedly\n' >>"$AE2_BASH_TEST_CANARY"
exit 127
SPY
    chmod 700 "$runner/bin/$cmd"
done
cp "$runner/bin/java" "$runner/jdk/bin/java"
ref=refs/heads/qa/workshop-268-combined-one-world
# GitHub's documented push fields; never read/export a real private event.
python3 -B - "$runner" "$ref" "$head" <<'PYEVENT'
import json
from pathlib import Path
import sys
root,ref,sha=Path(sys.argv[1]),sys.argv[2],sys.argv[3]
event=dict(ref=ref,created=True,deleted=False,forced=False,before="0"*40,after=sha,
           repository=dict(full_name="rjs2333/CraftAI",id=1504035015))
def put(name,obj): (root/name).write_text(json.dumps(obj))
put("push.json",event)
for name,changes in {
    "wrong.json":{"after":"0"*40},"old.json":{"before":sha},
    "nonboolean.json":{"created":"true"},"deleted.json":{"deleted":True},
    "forced.json":{"forced":True},"forced-string.json":{"forced":"false"},
    "repo.json":{"repository":{"full_name":"elsewhere/CraftAI","id":1504035015}},
    "repo-id.json":{"repository":{"full_name":"rjs2333/CraftAI","id":1504035016}},
    "repo-id-type.json":{"repository":{"full_name":"rjs2333/CraftAI","id":"1504035015"}},
}.items(): put(name,event|changes)
put("missing-forced.json",{k:v for k,v in event.items() if k!="forced"})
(root/"duplicate.json").write_text(json.dumps(event).replace('"created": true','"created": false, "created": true'))
PYEVENT
event="$runner/push.json"
link="$runner/linked.json"
ln -s "$event" "$link"
_run() {
    local via=$1 attempt=$2 which_ref=$3 event_path=$4 script=$5
    shift 5
    /usr/bin/env -i RUNNER_ENVIRONMENT="${TEST_RUNNER_KIND-github-hosted}" GITHUB_REPOSITORY_ID="${TEST_REPO_ID-1504035015}" HOME="$home" PATH="$runner/bin:/usr/bin:/bin" LANG=C.UTF-8 \
        GITHUB_ACTIONS="$via" GITHUB_REPOSITORY=rjs2333/CraftAI GITHUB_EVENT_NAME=push GITHUB_RUN_ATTEMPT="$attempt" \
        GITHUB_REF="$which_ref" GITHUB_SHA="$head" GITHUB_EVENT_PATH="$event_path" \
        CRAFTAI_WORKSHOP_QA_ROOT="$qa" CRAFTAI_WORKSHOP_ONE_SHOT=workshop-268-combined-readonly-single-v1 RUNNER_TEMP="$runner" \
        JAVA_HOME_21_X64="$runner/jdk" JAVA_HOME_25_X64="$runner/jdk" HMC_FILES_LOCATION="$home/hmc" \
        WORKSHOP_HMC_JAR="$home/headlessmc.jar" WORKSHOP_CLIENT_PROFILE="$profile" AE2_BASH_TEST_CANARY="$canary" \
        CRAFTAI_SHARED_GAME="$game" CRAFTAI_SHARED_RUN=0123456789abcdef \
        CRAFTAI_SHARED_JVM_FLAGS="-Dcraftai.live.game=$game -Dcraftai.live.run=0123456789abcdef -Dcraftai.live.mode=workshop_268_readonly -Dcraftai.live.wave.trace=true -Dcraftai.live.mek_heat_fixture=true" \
        /bin/bash "$qa/$script" "$@"
}
expect_refusal() {
    local label=$1
    shift
    if _run "$@" >"$runner/result" 2>&1; then
        printf 'FAIL synthetic gate let %s through\n' "$label" >&2
        exit 1
    fi
    if [[ "$(cat "$runner/result")" != "FAIL $label" || -e "$canary" ]]; then
        printf 'FAIL wrong cutoff or external command reached (%s)\n' "$label" >&2
        exit 1
    fi
}
for layer in entry private adapter; do
    args=()
    case "$layer" in
        entry) script=run-ci.sh ;;
        private) script=run-private.sh; args=("$game" 0123456789abcdef -- "$qa/launch-adapter.sh") ;;
        adapter) script=launch-adapter.sh ;;
    esac
    # Every non-official environment or payload must exit before launcher/apt/SDK can run.
    expect_refusal "${layer}_actions_only" false 1 "$ref" "$event" "$script" "${args[@]}"
    TEST_RUNNER_KIND=self-hosted expect_refusal "${layer}_github_hosted" true 1 "$ref" "$event" "$script" "${args[@]}"
    TEST_RUNNER_KIND='' expect_refusal "${layer}_github_hosted" true 1 "$ref" "$event" "$script" "${args[@]}"
    TEST_REPO_ID=1504035016 expect_refusal "${layer}_repository_id" true 1 "$ref" "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_attempt" true 2 "$ref" "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_ref" true 1 refs/heads/main "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_ref" true 1 refs/heads/qa/workshop-268-one-world-r2 "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_ref" true 1 refs/heads/qa/workshop-268-heat-one-world "$event" "$script" "${args[@]}"
    for bad in wrong duplicate old nonboolean deleted forced forced-string missing-forced repo repo-id repo-id-type; do
        expect_refusal "${layer}_creation_gate" true 1 "$ref" "$runner/$bad.json" "$script" "${args[@]}"
    done
    expect_refusal "${layer}_creation_gate" true 1 "$ref" "$link" "$script" "${args[@]}"
done
_run true 1 "$ref" "$event" run-ci.sh --check-only >"$runner/result" 2>&1
grep -Fxq 'PASS workshop_268_first_creation_and_locked_product' "$runner/result"
[[ ! -e "$canary" ]]
# On correct event the final shell reaches the exact file guard, not any downstream command.
expect_refusal adapter_checkout_boundary true 1 "$ref" "$event" launch-adapter.sh
# Each test really examined stdout/stderr and the sentinel; this is not a static grep for `&&`.
printf 'PASS real Bash interception: 61 refusals across three layers, 1 check-only acceptance; no curl/launcher/timeout/xvfb/env reached\n'

python3 -B "$qa/event_gate.py" --self-test-checkout
python3 -B "$qa/event_gate.py" --self-test-cleanup
# Test the actual configured hard timeout shape plus real TERM escalation with a harmless process.
grep -Fq 'timeout --kill-after=15s 11m "$adapter"' "$qa/run-private.sh"
python3 -B - <<'PYKILL'
import resource
import signal
import subprocess
resource.setrlimit(resource.RLIMIT_CORE,(0,0))
r=subprocess.run(("/usr/bin/timeout","--kill-after=0.15s","0.15s","/bin/bash","-c",
                  'trap ":" TERM; while :; do sleep 1; done'),capture_output=True,timeout=4)
assert r.returncode in (-signal.SIGKILL,128+signal.SIGKILL)
print("PASS client hard timeout: TERM-ignoring local control reached one bounded SIGKILL; no game")
PYKILL
