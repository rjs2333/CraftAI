#!/usr/bin/env bash
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_EVENT_NAME:-}" = push
test "${GITHUB_RUN_ATTEMPT:-}" = 1
test "${GITHUB_REF:-}" = refs/heads/qa/mekanism-configurator-companion-live
test "${CRAFTAI_WAVE_ONE_SHOT:-}" = explicit-mek-configurator-once-v1
export JAVA_HOME="${JAVA_HOME_21_X64:?missing Java 21}"
export PATH="$JAVA_HOME/bin:$PATH"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
command -v flock >/dev/null
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
qa="$root/qa/mek-configurator-live"
readonly_qa="$root/qa/mek-sides-live"
cd "$root"
python3 -B "$qa/guard.py"
shared_root="$root/.shared-mek-configurator-qa"
shared="$shared_root/qa/wave1-magic-shared"
test "$(git -C "$shared_root" rev-parse HEAD)" = 2c61f63c0780485088d82d171978eda1c210a643
test "$(git -C "$shared_root" rev-parse 'HEAD^{tree}')" = cb801d9063727dab482f623a7e197bc6eaf438ee
cmp dependencies.sha256 "$shared/dependencies.sha256"
home=$(mktemp -d "${RUNNER_TEMP:?}/craftai-mek-sides.XXXXXXXX")
trap 'rm -rf -- "$home"' EXIT
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
stage="$home/staged"
game="$stage/game"
inputs="$home/inputs"
mkdir -p "$HMC_FILES_LOCATION" "$inputs"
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
quiet frozen_mek_sides_product env CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
grep -Fx 'PASS sdk suite CombinedAdapterLuaTest' "$home/frozen_mek_sides_product-private.log"
mapfile -t mek_pin < <(python3 - "$readonly_qa/profile-lock.json" <<'PYLOCK'
import json,sys
p=json.load(open(sys.argv[1],encoding="utf-8"))["modus"]
assert p["name"]=="Mekanism-1.21.1-10.7.19.85.jar"
assert p["url"]=="https://cdn.modrinth.com/data/Ce6I4WUE/versions/5KzzycBT/"+p["name"]
assert p["sha256"]=="004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43"
print(p["name"],p["url"],p["sha256"],sep="\n")
PYLOCK
)
test "${#mek_pin[@]}" -eq 3
mek="$home/${mek_pin[0]}"
get "${mek_pin[1]}" "$mek" "${mek_pin[2]}"
printf 'PASS pinned_official_mek_10_7_19_85\n'
product=worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar
quiet source_only_mek_witness python3 -B "$qa/materialize-configurator.py" --shared "$shared" --inputs "$inputs" \
  --mek "$mek" --product "$root/build/$product" --output "$stage"
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"
# Dry run resolves runtime assets for this official profile, but doesn't invoke Minecraft.
quiet runtime_dry_run env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 8m \
  "$JAVA_HOME_25_X64/bin/java" -jar "$WAVE_HMC_JAR" launch --dry-run --target version-file "$WAVE_PROFILE"
quiet real_shell_rejection_controls python3 -B "$qa/test-shell-rejection.py" "$qa/run-ci.sh" "$stage"
quiet fixed_closeout_errors env PYTHONPATH="$stage" python3 -B "$qa/test-closeout.py" "$stage/verify-shared.py"
export CRAFTAI_SHARED_PRODUCT_SHA CRAFTAI_SHARED_WITNESS_SHA CRAFTAI_SHARED_WITNESS
CRAFTAI_SHARED_PRODUCT_SHA=$(sha256sum "$game/mods/$product" | cut -d' ' -f1)
CRAFTAI_SHARED_WITNESS_SHA=$(sha256sum "$game/mods/craftai-wave-shared-witness.jar" | cut -d' ' -f1)
test "$CRAFTAI_SHARED_PRODUCT_SHA" = c8eb02319997b1b12ef33f21731a3bb969d50f5e0554f4352993e9029fb9fbe1
test "$CRAFTAI_SHARED_WITNESS_SHA" = 557448fd3790064dd4705e3c36e77d109036fda082c21ab3b930991e98b37756
CRAFTAI_SHARED_WITNESS=mek-configurator-companion-once
printf 'PASS product_sha256=%s\nPASS witness_sha256=%s\n' "$CRAFTAI_SHARED_PRODUCT_SHA" "$CRAFTAI_SHARED_WITNESS_SHA"
printf 'STAGE companion_configurator_client_one_start\n'
if ! "$stage/run-private.sh" "$game" "$run" -- "$stage/launch-adapter.sh"; then
  python3 -B "$stage/summarize-startup.py" "$game"
  exit 1
fi
printf 'PASS companion_configurator_fixture_closed\n'
