#!/usr/bin/env bash
# QA-only first push. Never invoked by a normal push, PR, dispatch, or old attempt.
set -euo pipefail
umask 077
refuse() { printf 'FAIL entry_%s\n' "$1" >&2; exit 1; }
[[ "${GITHUB_ACTIONS:-}" == true ]] || refuse actions_only
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted ]] || refuse github_hosted
[[ "${GITHUB_REPOSITORY:-}" == rjs2333/CraftAI ]] || refuse repository
[[ "${GITHUB_REPOSITORY_ID:-}" == 1504035015 ]] || refuse repository_id
[[ "${GITHUB_REF:-}" == refs/heads/qa/workshop-268-ars-skillforge-one-world-r2 ]] || refuse ref
[[ "${GITHUB_EVENT_NAME:-}" == push ]] || refuse event
[[ "${GITHUB_RUN_ATTEMPT:-}" == 1 ]] || refuse attempt
product_commit=7a3b1cae8115614d1b5ad2cce06478be24362646
product_tree=af6b9b9bc21052c3c9407de12a7d32129d6438b5
qa=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=$(cd "$qa/../.." && pwd -P)
cd "$root"
head=$(git rev-parse HEAD) || refuse revision
product_parent=3a191301e99adf0a9174710b6fdd67abb11f6e13
[[ "$(git show -s --format=%P "$head")" == "$product_commit" ]] || refuse product_revision
[[ "$(git show -s --format=%P "$product_commit")" == "$product_parent" ]] || refuse product_parent
[[ "$(git rev-parse "$product_commit^{tree}")" == "$product_tree" ]] || refuse product_tree
python3 -B "$qa/event_gate.py" "${GITHUB_EVENT_PATH:-}" "$head" || refuse creation_gate
phase=shared
if [[ "$#" == 1 && "$1" == --check-only ]]; then phase=early; fi
python3 -B "$qa/event_gate.py" --checkout "$root" "$head" "$phase" || refuse checkout_boundary
printf 'PASS workshop_268_first_creation_and_locked_product\n'
if [[ "$#" == 1 && "$1" == --check-only ]]; then exit 0; fi
[[ "$#" == 0 ]] || refuse args
[[ "${CRAFTAI_WORKSHOP_ONE_SHOT:-}" == workshop-268-ars-skillforge-session-v4 ]] || refuse opt_in
[[ "${RUNNER_TEMP:-}" =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse runner_tmp
tmp=$(realpath -e -- "$RUNNER_TEMP") || refuse runner_tmp
[[ -n "${JAVA_HOME_21_X64:-}" ]] || refuse jdk21
[[ -x "$JAVA_HOME_21_X64/bin/java" ]] || refuse jdk21
[[ -n "${JAVA_HOME_25_X64:-}" ]] || refuse jdk25
[[ -x "$JAVA_HOME_25_X64/bin/java" ]] || refuse jdk25
export JAVA_HOME="$JAVA_HOME_21_X64"
export PATH="$JAVA_HOME/bin:/usr/bin:/bin"
command -v xvfb-run >/dev/null || refuse xvfb
command -v flock >/dev/null || refuse flock
shared_root="$root/.shared-workshop-qa"
shared="$shared_root/qa/wave1-magic-shared"
[[ "$(git -C "$shared_root" rev-parse HEAD)" == 2c61f63c0780485088d82d171978eda1c210a643 ]] || refuse shared_commit
[[ "$(git -C "$shared_root" rev-parse 'HEAD^{tree}')" == cb801d9063727dab482f623a7e197bc6eaf438ee ]] || refuse shared_tree
home=$(mktemp -d "$tmp/craftai-workshop-268.XXXXXXXX") || refuse private_home
home_identity=$(stat -c '%d:%i' -- "$home") || refuse private_home_identity
client_stage=not_started
cleanup() {
    local status=$?
    trap - EXIT
    if [[ "$client_stage" == invoked ]]; then
        if ! python3 -B "$qa/client_session.py" --check-proof "$home/.client-session-quiet"; then
            refuse private_home_retained_client_unverified
        fi
    fi
    if ! python3 -B "$qa/event_gate.py" --clean-runner-home "$tmp" "$home" "$home_identity"; then
        refuse private_home_cleanup
    fi
    exit "$status"
}
trap cleanup EXIT
run=$(python3 -B -c 'import secrets;print(secrets.token_hex(8))') || refuse nonce
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
export CRAFTAI_WORKSHOP_QA_ROOT="$qa"
inputs="$home/inputs"
modpins="$home/runtime-pins"
stage="$home/stage"
game="$stage/game"
mkdir -p "$HMC_FILES_LOCATION" "$inputs" "$modpins" || refuse private_dirs
quiet() {
    local label=$1
    shift
    if ! "$@" >"$home/$label-private.log" 2>&1; then
        refuse "$label"
    fi
    printf 'PASS %s\n' "$label"
}
quiet locked_sdk_inputs python3 -B ci/prepare-sdk-inputs.py "$inputs"
export WORKSHOP_CLIENT_PROFILE="$inputs/mc/versions/neoforge-21.1.268/neoforge-21.1.268.json"
quiet pinned_loader_profile python3 - "$WORKSHOP_CLIENT_PROFILE" <<'PY'
import json
from pathlib import Path
import sys
p=Path(sys.argv[1])
assert p.is_file() and not p.is_symlink()
j=json.loads(p.read_bytes())
assert (j["id"],j["inheritsFrom"],j["mainClass"])==("neoforge-21.1.268","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher")
a=j["arguments"]["game"]
assert any(a[i:i+2]==["--fml.neoForgeVersion","21.1.268"] for i in range(len(a)))
PY
export WORKSHOP_HMC_JAR="$home/headlessmc.jar"
if ! python3 -B "$qa/fetch-runtime.py" --home "$home"; then refuse pinned_assets; fi
printf 'PASS eight_official_8_7_runtime_mods\n'
# The product build writes build/ and compiler temporaries: keep them in RUNNER_TEMP, not in checkout.
frozen_src="$home/build-checkout"
mkdir -m 700 "$frozen_src" || refuse frozen_build_dir
git archive --format=tar "$product_commit" | tar -xf - -C "$frozen_src" || refuse frozen_product_export
(
    cd "$frozen_src"
    quiet frozen_workshop_268_product env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" LANG=C.UTF-8 \
        CRAFTAI_INPUTS="$inputs" timeout --kill-after=15s 7m ./check all
)
grep -Fx 'PASS sdk suite Ae2LayoutLinkLuaTest' "$home/frozen_workshop_268_product-private.log" || refuse product_sdk_suite
grep -Fx 'PASS sdk suite ArsSourceLuaTest' "$home/frozen_workshop_268_product-private.log" || refuse ars_source_sdk_suite
grep -Fx 'PASS sdk suite WorkshopOptionalAbsenceTest' "$home/frozen_workshop_268_product-private.log" || refuse optional_sdk_suite
product="$frozen_src/build/worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar"
quiet staged_exact_workshop_268_witness python3 -B "$qa/materialize.py" \
    --shared "$shared" --inputs "$inputs" --product "$product" --mods "$modpins" --output "$stage" --stage-runtime
for f in saves servers.dat craftai-wave-private.jsonl; do
    [[ ! -e "$game/$f" ]] || refuse nonempty_profile
    [[ ! -L "$game/$f" ]] || refuse nonempty_profile
done
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' >"$game/options.txt"
cat >"$HMC_FILES_LOCATION/config.properties" <<CONFIG
hmc.java.versions=$JAVA_HOME
hmc.files.game=$game
hmc.files.game-for-each-version=false
hmc.files.mc=$inputs/mc
hmc.files.mc-detect=false
hmc.jline.enabled=false
hmc.launcher.crash-report-watcher=true
CONFIG
# Prepare pinned runtime/assets, without starting the client.
quiet runtime_dry_run env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
    LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout --kill-after=15s 8m \
    "$JAVA_HOME_25_X64/bin/java" -jar "$WORKSHOP_HMC_JAR" launch --dry-run --target version-file "$WORKSHOP_CLIENT_PROFILE"
export CRAFTAI_SHARED_PRODUCT_SHA=7042a3522e7c2fd716b6c0c4e5e63f98150618766fbbd6a29a8b18e793bdab4f
export CRAFTAI_SHARED_WITNESS_SHA=0e199f68b7e875c0e671ff67e42f428ece997e3c76532b4c9216a91a5effa4f6
printf 'PASS product_sha256=%s\nPASS witness_sha256=%s\n' "$CRAFTAI_SHARED_PRODUCT_SHA" "$CRAFTAI_SHARED_WITNESS_SHA"
printf 'STAGE one_workshop_268_ars_skillforge_eighteen_case_world\n'
client_stage=invoked
if ! "$stage/run-private.sh" "$game" "$run" -- "$qa/launch-adapter.sh"; then
    python3 -B "$qa/summarize-diag.py" "$game/shared-client-console.private.log" || :
    refuse native_scene_rejected
fi
printf 'PASS one_workshop_268_world_closed_native_save_and_eighteen_receipts\n'
