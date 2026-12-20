#!/usr/bin/env bash
# QA-only first push. Never invoked by a normal push, PR, dispatch, or old attempt.
set -euo pipefail
umask 077
refuse() { printf 'FAIL entry_%s\n' "$1" >&2; exit 1; }
[[ "${GITHUB_ACTIONS:-}" == true ]] || refuse actions_only
[[ "${GITHUB_REPOSITORY:-}" == rjs2333/CraftAI ]] || refuse repository
[[ "${GITHUB_REF:-}" == refs/heads/qa/workshop-268-one-world-live ]] || refuse ref
[[ "${GITHUB_EVENT_NAME:-}" == push ]] || refuse event
[[ "${GITHUB_RUN_ATTEMPT:-}" == 1 ]] || refuse attempt
product_commit=01d15fcca134c53fcf39d279816f9a492009cecd
product_tree=0e0d1a7ea97d4e70c828eb94f21879f2c0afe2e6
readonly_tree=d85feb53ea3a8c91320b5fc94516b3a4518bb343
public_ae2_base=9141ba7af14110e03ac5bedeff70aa0727a729fb
qa=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=$(cd "$qa/../.." && pwd -P)
cd "$root"
head=$(git rev-parse HEAD) || refuse revision
[[ "$(git show -s --format=%P "$head")" == "$product_commit" ]] || refuse product_parent
[[ "$(git rev-parse 'HEAD~2^{tree}')" == "$readonly_tree" ]] || refuse readonly_ancestor
[[ "$(git rev-parse 'HEAD^^^')" == "$public_ae2_base" ]] || refuse public_ae2_ancestor
[[ "$(git rev-parse "$product_commit^{tree}")" == "$product_tree" ]] || refuse product_tree
python3 -B "$qa/event_gate.py" "${GITHUB_EVENT_PATH:-}" "$head" || refuse creation_gate
if ! git diff --name-status --no-renames HEAD^ HEAD | awk -F '\t' '
  BEGIN {
    n=split(".github/workflows/workshop-268-one-world.yml " \
      "README.zh-CN.md event_gate.py launch-adapter.sh materialize.py official-mods.tsv " \
      "run-ci.sh run-private.sh shared-source.sha256 src/craftai/wave/ae2/Ae2EdgeCases.java " \
      "src/craftai/wave/ae2/Ae2Diagnostics.java src/craftai/wave/layout/LayoutCases.java " \
      "src/craftai/wave/meksides/MekSidesCases.java src/craftai/wave/WorkshopParking.java summarize-diag.py test-closeout.py test-entry-cutoff.sh verify-shared.py", paths, " ")
    for(i=1;i<=n;i++) allowed[(i==1?"":"qa/workshop-268-live/") paths[i]]=1
  }
  $1!="A" || !($2 in allowed) || seen[$2]++ || NF!=2 { bad=1 }
  END { exit !(NR==n && !bad) }'; then
    refuse unrelated_revision
fi
if ! git diff --quiet; then refuse dirty_checkout; fi
if ! git diff --cached --quiet; then refuse dirty_checkout; fi
printf 'PASS workshop_268_first_creation_and_locked_product\n'
if [[ "$#" == 1 && "$1" == --check-only ]]; then exit 0; fi
[[ "$#" == 0 ]] || refuse args
[[ "${CRAFTAI_WORKSHOP_ONE_SHOT:-}" == workshop-268-readonly-single-v1 ]] || refuse opt_in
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
trap 'rm -rf -- "$home"' EXIT
run=$(python3 -B -c 'import secrets;print(secrets.token_hex(8))') || refuse nonce
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
export CRAFTAI_WORKSHOP_QA_ROOT="$qa"
inputs="$home/inputs"
modpins="$home/runtime-pins"
stage="$home/stage"
game="$stage/game"
mkdir -p "$HMC_FILES_LOCATION" "$inputs" "$modpins" || refuse private_dirs
get() {
    local url=$1 file=$2 hash=$3
    if ! curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location --retry 2 \
        --connect-timeout 20 --max-time 90 --max-filesize 90000000 "$url" -o "$file" >"$home/bootstrap-private.log" 2>&1; then
        refuse pinned_download
    fi
    if ! printf '%s  %s\n' "$hash" "$file" | sha256sum --strict -c - >>"$home/bootstrap-private.log" 2>&1; then
        refuse pinned_digest
    fi
}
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
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$WORKSHOP_HMC_JAR" \
    a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
mapfile -t pins < "$qa/official-mods.tsv"
[[ "${#pins[@]}" == 8 ]] || refuse mod_pins
for line in "${pins[@]}"; do
    IFS=$'\t' read -r file expected url <<<"$line"
    [[ "$file" =~ ^[A-Za-z0-9._+-]+\.jar$ ]] || refuse pin_name
    [[ "$expected" =~ ^[a-f0-9]{64}$ ]] || refuse pin_digest
    if [[ "$file" == geckolib-neoforge-1.21.1-4.9.6.jar ]]; then
        [[ "$url" == https://www.cursemaven.com/curse/maven/geckolib-388172/9939003/geckolib-388172-9939003.jar ]] || refuse pin_url
    else
        [[ "$url" =~ ^https://mediafilez\.forgecdn\.net/files/[0-9]{4,5}/[0-9]{3}/[A-Za-z0-9._+-]+\.jar$ ]] || refuse pin_url
        [[ "${url##*/}" == "$file" ]] || refuse pin_url
    fi
    get "$url" "$modpins/$file" "$expected"
done
printf 'PASS eight_official_8_7_runtime_mods\n'
quiet frozen_workshop_268_product env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" LANG=C.UTF-8 \
    CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
grep -Fx 'PASS sdk suite Ae2LayoutLinkLuaTest' "$home/frozen_workshop_268_product-private.log" || refuse product_sdk_suite
grep -Fx 'PASS sdk suite WorkshopOptionalAbsenceTest' "$home/frozen_workshop_268_product-private.log" || refuse optional_sdk_suite
product="$root/build/worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar"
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
    LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 8m \
    "$JAVA_HOME_25_X64/bin/java" -jar "$WORKSHOP_HMC_JAR" launch --dry-run --target version-file "$WORKSHOP_CLIENT_PROFILE"
export CRAFTAI_SHARED_PRODUCT_SHA=a85ba37caaa7cc64f7e15f31309567b914a0202d620a25f9755706c9a4eead76
export CRAFTAI_SHARED_WITNESS_SHA=1d3b9affb298aab3e653a96725454da8b5586da17f4aa95aa7d852977e851d47
printf 'PASS product_sha256=%s\nPASS witness_sha256=%s\n' "$CRAFTAI_SHARED_PRODUCT_SHA" "$CRAFTAI_SHARED_WITNESS_SHA"
printf 'STAGE one_workshop_268_five_case_world\n'
if ! "$stage/run-private.sh" "$game" "$run" -- "$qa/launch-adapter.sh"; then
    python3 -B "$qa/summarize-diag.py" "$game/shared-client-console.private.log" || :
    refuse native_scene_rejected
fi
printf 'PASS one_workshop_268_world_closed_native_save_and_five_receipts\n'
