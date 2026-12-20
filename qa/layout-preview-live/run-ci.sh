#!/usr/bin/env bash
set -euo pipefail
umask 077
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
qa="$root/qa/layout-preview-live"
cd "$root"
head=$(git rev-parse HEAD)
test "$(git show -s --format=%P "$head")" = 0d46e0eab3635f0b8e1544e9de7300015dd26769
test "$(git rev-parse 'HEAD^^')" = f27fabd71c34bed4b0c867e3eb8d7326d34392d5
test "$(git rev-parse '0d46e0eab3635f0b8e1544e9de7300015dd26769^{tree}')" = 614e9a941a9cc66f6cca7531414571e8bb6aba65
python3 -B "$qa/event_gate.py" "${GITHUB_EVENT_PATH:?}" "$head"
git diff --name-status HEAD^ HEAD | awk -F '\t' '
  BEGIN {
    allowed[".github/workflows/layout-preview-one-world.yml"]=1
    allowed["qa/layout-preview-live/GITHUB.zh-CN.md"]=1
    allowed["qa/layout-preview-live/event_gate.py"]=1
    allowed["qa/layout-preview-live/launch-adapter.sh"]=1
    allowed["qa/layout-preview-live/run-ci.sh"]=1
    allowed["qa/layout-preview-live/test-event-gate.py"]=1
  }
  $1 != "A" || !($2 in allowed) || seen[$2]++ { bad=1 }
  END { exit !(NR==6 && !bad) }'
printf 'PASS exact_public_baseline_and_creation_event\n'
if [[ "$#" = 1 && "$1" = --check-only ]]; then exit 0; fi
test "$#" = 0
test "${CRAFTAI_LAYOUT_ONE_SHOT:-}" = layout-preview-readonly-explicit-v1
export JAVA_HOME="${JAVA_HOME_21_X64:?}"
export PATH="$JAVA_HOME/bin:$PATH"
test -x "${JAVA_HOME_25_X64:?}/bin/java"
command -v xvfb-run >/dev/null
command -v flock >/dev/null
shared_root="$root/.shared-layout-qa"
shared="$shared_root/qa/wave1-magic-shared"
test "$(git -C "$shared_root" rev-parse HEAD)" = 2c61f63c0780485088d82d171978eda1c210a643
test "$(git -C "$shared_root" rev-parse 'HEAD^{tree}')" = cb801d9063727dab482f623a7e197bc6eaf438ee
cmp dependencies.sha256 "$shared/dependencies.sha256"

home=$(mktemp -d "${RUNNER_TEMP:?}/craftai-layout-preview.XXXXXXXX")
trap 'rm -rf -- "$home"' EXIT
run=$(python3 -c 'import secrets;print(secrets.token_hex(8))')
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
inputs="$home/inputs"
modpins="$home/runtime-pins"
stage="$home/stage"
game="$stage/game"
mkdir -p "$HMC_FILES_LOCATION" "$inputs" "$modpins"
get() {
  if ! { curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location --retry 2 \
    --connect-timeout 20 --max-time 90 --max-filesize 90000000 "$1" -o "$2" &&
    printf '%s  %s\n' "$3" "$2" | sha256sum --strict -c -; } >>"$home/bootstrap-private.log" 2>&1; then
    printf 'FAIL pinned_official_download\n' >&2
    exit 1
  fi
}
quiet() {
  local stage_name=$1
  shift
  if ! "$@" >"$home/$stage_name-private.log" 2>&1; then
    printf 'FAIL %s\n' "$stage_name" >&2
    exit 1
  fi
  printf 'PASS %s\n' "$stage_name"
}
quiet entry_gate_controls python3 -B "$qa/test-event-gate.py"
quiet locked_sdk_inputs python3 -B ci/prepare-sdk-inputs.py "$inputs"
export LAYOUT_CLIENT_PROFILE="$inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
quiet pinned_loader_profile python3 - "$LAYOUT_CLIENT_PROFILE" <<'PY'
import json,sys
from pathlib import Path
p=Path(sys.argv[1]);assert p.is_file() and not p.is_symlink()
j=json.loads(p.read_bytes())
assert (j["id"],j["inheritsFrom"],j["mainClass"])==("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher")
a=j["arguments"]["game"];assert any(a[i:i+2]==["--fml.neoForgeVersion","21.1.267"] for i in range(len(a)))
PY
export LAYOUT_HMC_JAR="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$LAYOUT_HMC_JAR" \
  a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
mapfile -t pins < "$qa/official-mods.tsv"
test "${#pins[@]}" = 6
for line in "${pins[@]}"; do
  IFS=$'\t' read -r file expected url <<<"$line"
  [[ "$file" =~ ^[A-Za-z0-9._+-]+\.jar$ && "$expected" =~ ^[a-f0-9]{64}$ ]]
  if [[ "$file" = geckolib-neoforge-1.21.1-4.9.6.jar ]]; then
    test "$url" = https://www.cursemaven.com/curse/maven/geckolib-388172/9939003/geckolib-388172-9939003.jar
  else
    [[ "$url" =~ ^https://mediafilez\.forgecdn\.net/files/[0-9]{4,5}/[0-9]{3}/[A-Za-z0-9._+-]+\.jar$ && "${url##*/}" = "$file" ]]
  fi
  get "$url" "$modpins/$file" "$expected"
done
printf 'PASS six_pinned_official_mods\n'
quiet frozen_readonly_product env CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
grep -Fx 'PASS sdk suite LayoutContainmentTest' "$home/frozen_readonly_product-private.log"
grep -Fx 'PASS sdk suite LayoutPreviewLuaTest' "$home/frozen_readonly_product-private.log"
product="$root/build/worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar"
quiet staged_exact_witness python3 -B "$qa/materialize.py" \
  --shared "$shared" --inputs "$inputs" --product "$product" --runtime-mods "$modpins" --output "$stage"
quiet witness_lua_contract python3 -B "$qa/test-lua.py" "$inputs" "$stage" "$product"
test ! -e "$game/saves" && test ! -L "$game/saves" && test ! -e "$game/servers.dat" && test ! -L "$game/servers.dat"
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"
cat > "$HMC_FILES_LOCATION/config.properties" <<CONFIG
hmc.java.versions=$JAVA_HOME
hmc.files.game=$game
hmc.files.game-for-each-version=false
hmc.files.mc=$inputs/mc
hmc.files.mc-detect=false
hmc.jline.enabled=false
hmc.launcher.crash-report-watcher=true
CONFIG
# Downloads/checks official assets here but does not launch Minecraft.
quiet runtime_dry_run env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 CI=true GITHUB_ACTIONS=true timeout 8m \
  "$JAVA_HOME_25_X64/bin/java" -jar "$LAYOUT_HMC_JAR" launch --dry-run --target version-file "$LAYOUT_CLIENT_PROFILE"
export CRAFTAI_SHARED_PRODUCT_SHA CRAFTAI_SHARED_WITNESS_SHA CRAFTAI_SHARED_WITNESS
CRAFTAI_SHARED_PRODUCT_SHA=$(sha256sum "$game/mods/${product##*/}" | cut -d' ' -f1)
CRAFTAI_SHARED_WITNESS_SHA=$(sha256sum "$game/mods/craftai-wave-shared-witness.jar" | cut -d' ' -f1)
CRAFTAI_SHARED_WITNESS=layout-preview-shared-explicit
printf 'PASS product_sha256=%s\nPASS witness_sha256=%s\n' "$CRAFTAI_SHARED_PRODUCT_SHA" "$CRAFTAI_SHARED_WITNESS_SHA"
printf 'STAGE one_native_preview_only_start\n'
if ! "$stage/run-private.sh" "$game" "$run" -- "$qa/launch-adapter.sh"; then
  # Do not dump logs/paths/UUIDs from the public job. Conditions are fixed receipt labels.
  if [[ -f "$game/shared-client-console.private.log" ]]; then
    grep -Ex 'CRAFTAI_WAVE_FAILED (client|server) (startup|world|bind|layout_powah|layout_ars|layout_blocked|layout_denied|save)' \
      "$game/shared-client-console.private.log" | head -n 1 || true
  fi
  exit 1
fi
printf 'PASS preview_only_world_closed_and_regions_verified\n'
