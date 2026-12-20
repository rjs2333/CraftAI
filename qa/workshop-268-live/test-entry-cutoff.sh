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
ref=refs/heads/qa/workshop-268-one-world-live
zero=0000000000000000000000000000000000000000
event="$runner/push.json"
printf '{"ref":"%s","created":true,"deleted":false,"before":"%s","after":"%s"}\n' "$ref" "$zero" "$head" >"$event"
wrong="$runner/wrong.json"
printf '{"ref":"%s","created":true,"deleted":false,"before":"%s","after":"%s"}\n' "$ref" "$zero" "$zero" >"$wrong"
dup="$runner/duplicate.json"
printf '{"ref":"%s","created":false,"created":true,"deleted":false,"before":"%s","after":"%s"}\n' "$ref" "$zero" "$head" >"$dup"
old="$runner/old.json"
printf '{"ref":"%s","created":true,"deleted":false,"before":"%s","after":"%s"}\n' "$ref" "$head" "$head" >"$old"
link="$runner/linked.json"
ln -s "$event" "$link"
_run() {
    local via=$1 attempt=$2 which_ref=$3 event_path=$4 script=$5
    shift 5
    /usr/bin/env -i HOME="$home" PATH="$runner/bin:/usr/bin:/bin" LANG=C.UTF-8 \
        GITHUB_ACTIONS="$via" GITHUB_REPOSITORY=rjs2333/CraftAI GITHUB_EVENT_NAME=push GITHUB_RUN_ATTEMPT="$attempt" \
        GITHUB_REF="$which_ref" GITHUB_SHA="$head" GITHUB_EVENT_PATH="$event_path" \
        CRAFTAI_WORKSHOP_QA_ROOT="$qa" CRAFTAI_WORKSHOP_ONE_SHOT=workshop-268-readonly-single-v1 RUNNER_TEMP="$runner" \
        JAVA_HOME_21_X64="$runner/jdk" JAVA_HOME_25_X64="$runner/jdk" HMC_FILES_LOCATION="$home/hmc" \
        WORKSHOP_HMC_JAR="$home/headlessmc.jar" WORKSHOP_CLIENT_PROFILE="$profile" AE2_BASH_TEST_CANARY="$canary" \
        CRAFTAI_SHARED_GAME="$game" CRAFTAI_SHARED_RUN=0123456789abcdef \
        CRAFTAI_SHARED_JVM_FLAGS="-Dcraftai.live.game=$game -Dcraftai.live.run=0123456789abcdef -Dcraftai.live.mode=workshop_268_readonly -Dcraftai.live.wave.trace=true" \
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
    # Primary regression: left side false with right side deliberately TRUE in all three shells.
    expect_refusal "${layer}_actions_only" false 1 "$ref" "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_attempt" true 2 "$ref" "$event" "$script" "${args[@]}"
    expect_refusal "${layer}_ref" true 1 refs/heads/main "$event" "$script" "${args[@]}"
    for bad in "$wrong" "$dup" "$old" "$link"; do
        expect_refusal "${layer}_creation_gate" true 1 "$ref" "$bad" "$script" "${args[@]}"
    done
done
_run true 1 "$ref" "$event" run-ci.sh --check-only >"$runner/result" 2>&1
grep -Fxq 'PASS workshop_268_first_creation_and_locked_product' "$runner/result"
[[ ! -e "$canary" ]]
# On correct event the final shell reaches the exact file guard, not any downstream command.
expect_refusal adapter_hmc_jar true 1 "$ref" "$event" launch-adapter.sh
# Each test really examined stdout/stderr and the sentinel; this is not a static grep for `&&`.
printf 'PASS real Bash interception: 22 refusals across three layers, 1 check-only acceptance; no curl/launcher/timeout/xvfb/env reached\n'
