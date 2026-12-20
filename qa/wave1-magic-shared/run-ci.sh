#!/usr/bin/env bash
set -euo pipefail
umask 077
export JAVA_HOME="${JAVA_HOME_21_X64:?missing Java 21}"
export PATH="$JAVA_HOME/bin:$PATH"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
command -v flock >/dev/null
test "${GITHUB_ACTIONS:-}" = true && test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_EVENT_NAME:-}" = push && test "${GITHUB_RUN_ATTEMPT:-}" = 1
test "${GITHUB_REF:-}" = refs/heads/qa/wave1-magic-shared-live
test "${CRAFTAI_WAVE_ONE_SHOT:-}" = explicit-wave1-magic-thin-v1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
qa="$root/qa/wave1-magic-shared"
cd "$root"
# No silent retries from a subsequent branch update. The GitHub guard checks the
# same event; this second guard is evaluated from the actual local event file.
python3 - "${GITHUB_EVENT_PATH:?}" "${GITHUB_SHA:?}" <<'PY'
import json,sys
with open(sys.argv[1]) as f: event=json.load(f)
assert event.get("created") is True and event.get("deleted") is False
assert event.get("before")=="0"*40 and event.get("after")==sys.argv[2]
assert event.get("ref")=="refs/heads/qa/wave1-magic-shared-live"
PY
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
test "$(git rev-parse HEAD^)" = f27fabd71c34bed4b0c867e3eb8d7326d34392d5
git diff --name-status HEAD^ HEAD | awk -F '\t' '
  $1 != "A" || ($2 != ".github/workflows/wave1-magic-shared.yml" && $2 !~ /^qa\/wave1-magic-shared\/.*\.(py|sh|tsv|md|sha256|java|toml)$/) { bad=1 }
  END { exit ! (NR>0 && !bad) }
'
cmp dependencies.sha256 "$qa/dependencies.sha256"
home=$(mktemp -d "${RUNNER_TEMP:?}/craftai-wave1-magic.XXXXXXXX")
trap 'rm -rf -- "$home"' EXIT
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
game="$home/game"
inputs="$home/inputs"
mkdir -p "$HMC_FILES_LOCATION" "$game/mods" "$inputs"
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

get() {
  if ! { curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location --retry 2 \
    --connect-timeout 20 --max-time 90 --max-filesize 90000000 "$1" -o "$2" &&
    printf '%s  %s\n' "$3" "$2" | sha256sum --strict -c -; } >>"$home/bootstrap-private.log" 2>&1; then
    printf 'FAIL official_download_or_digest\n' >&2
    exit 1
  fi
}
quiet() {
  local stage=$1
  shift
  if ! "$@" >"$home/$stage-private.log" 2>&1; then
    printf 'FAIL %s\n' "$stage" >&2
    exit 1
  fi
  printf 'PASS %s\n' "$stage"
}
# Standard public SDK setup already validated in CI. Installs the immutable
# vanilla version and official .267 profile, no client launched in this stage.
quiet locked_compile_inputs python3 -B ci/prepare-sdk-inputs.py "$inputs"
export WAVE_PROFILE="$inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
quiet profile_identity python3 - "$WAVE_PROFILE" <<'PY'
import json,sys
from pathlib import Path
p=Path(sys.argv[1]);assert p.is_file() and not p.is_symlink()
data=json.loads(p.read_bytes())
assert (data["id"],data["inheritsFrom"],data["mainClass"])==("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher")
args=data["arguments"]["game"];assert any(args[i:i+2]==["--fml.neoForgeVersion","21.1.267"] for i in range(len(args)))
PY
export WAVE_HMC_JAR="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$WAVE_HMC_JAR" \
  a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
# Dry run resolves runtime assets for this official profile, but doesn't invoke Minecraft.
quiet runtime_dry_run env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 8m \
  "$JAVA_HOME_25_X64/bin/java" -jar "$WAVE_HMC_JAR" launch --dry-run --target version-file "$WAVE_PROFILE"
quiet frozen_wave1_product env CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
grep -Fx 'PASS sdk suite CombinedAdapterLuaTest' "$home/frozen_wave1_product-private.log"
install -m 0600 "$inputs/game/mods/mineai-0.1.4-neoforge-1.21.1.jar" "$game/mods/"
product=worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar
install -m 0600 "build/$product" "$game/mods/"
mapfile -t pins < "$qa/mod-inputs.tsv"
mapfile -t urls < "$qa/upstream-downloads.tsv"
test "${#pins[@]}" -eq 6 && test "${#urls[@]}" -eq 6
mods=()
for i in "${!pins[@]}"; do
  IFS=$'\t' read -r url file <<<"${urls[$i]}"
  IFS=$'\t' read -r name sha <<<"${pins[$i]}"
  [[ "$file" =~ ^[A-Za-z0-9._+-]+\.jar$ && "$sha" =~ ^[a-f0-9]{64}$ ]]
  if [[ "$name" == GeckoLib ]]; then
    test "$url" = https://www.cursemaven.com/curse/maven/geckolib-388172/9939003/geckolib-388172-9939003.jar
  else
    [[ "$url" =~ ^https://mediafilez\.forgecdn\.net/files/[0-9]{4,5}/[0-9]{3}/[A-Za-z0-9._+-]+\.jar$ && "${url##*/}" == "$file" ]]
  fi
  mod="$game/mods/$file"
  get "$url" "$mod" "$sha"
  mods+=("$mod")
done
printf 'PASS six_exact_official_magic_mods\n'
witness="$game/mods/craftai-wave-shared-witness.jar"
quiet source_only_witness_compile python3 -B "$qa/build-witness.py" "$inputs" "$witness" "${mods[@]}"
quiet synthetic_closeout_controls python3 -B "$qa/test-closeout.py"
export CRAFTAI_SHARED_PRODUCT_SHA CRAFTAI_SHARED_WITNESS_SHA CRAFTAI_SHARED_WITNESS
CRAFTAI_SHARED_PRODUCT_SHA=$(sha256sum "$game/mods/$product" | cut -d' ' -f1)
CRAFTAI_SHARED_WITNESS_SHA=$(sha256sum "$witness" | cut -d' ' -f1)
test "$CRAFTAI_SHARED_PRODUCT_SHA" = de1ce41d71b9d62d73b4275307c62a2f159ff10eb4203fc5ac0421849b0c9442
test "$CRAFTAI_SHARED_WITNESS_SHA" = 1bc112a48c7c52b62c3ebf342f5176fb3cd19e94582dd0ab2099f50169800967
CRAFTAI_SHARED_WITNESS=ars-occultism-shared-explicit
printf 'PASS product_sha256=%s\nPASS witness_sha256=%s\n' "$CRAFTAI_SHARED_PRODUCT_SHA" "$CRAFTAI_SHARED_WITNESS_SHA"
printf 'STAGE shared_native_client_one_start\n'
if ! "$qa/run-private.sh" "$game" "$run" -- "$qa/launch-adapter.sh"; then
  python3 -B "$qa/summarize-startup.py" "$game"
  exit 1
fi
printf 'PASS shared_native_fixture_closed\n'
