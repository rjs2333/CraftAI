#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${JAVA_HOME_21_X64:?}" "${JAVA_HOME_25_X64:?}" "${RUNNER_TEMP:?}"
export JAVA_HOME="$JAVA_HOME_21_X64" PATH="$JAVA_HOME_21_X64/bin:$PATH"
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
qa="$root/qa/enrichment-owner-physical"
python3 -B "$qa/one_shot.py" github-gate
home=$(mktemp -d "$RUNNER_TEMP/owner-physical-r2.XXXXXXXX")
cleanup() {
    case "$home" in "$RUNNER_TEMP"/owner-physical-r2.*) rm -rf -- "$home" ;; *) return 1 ;; esac
}
trap cleanup EXIT
export HOME="$home" HMC_FILES_LOCATION="$home/hmc"
inputs="$home/inputs"
game="$home/game"
mkdir -p "$inputs" "$HMC_FILES_LOCATION"
cat > "$HMC_FILES_LOCATION/config.properties" <<CONFIG
hmc.java.versions=$JAVA_HOME
hmc.files.game=$game
hmc.files.game-for-each-version=false
hmc.files.mc=$inputs/mc
hmc.files.mc-detect=false
hmc.jline.enabled=false
hmc.launcher.crash-report-watcher=true
CONFIG
quiet() {
  local stage=$1
  shift
  if ! "$@" >"$home/$stage.private" 2>&1; then printf 'FAIL %s\n' "$stage" >&2; exit 1; fi
  printf 'PASS %s\n' "$stage"
}
get() {
  if ! { curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location --retry 2 \
         --connect-timeout 20 --max-time 90 --max-filesize 90000000 "$1" -o "$2" \
         && printf '%s  %s\n' "$3" "$2" | sha256sum --check --strict; } >"$home/fetch.private" 2>&1; then
    printf '%s\n' 'FAIL official_download_or_digest' >&2; exit 1
  fi
}
quiet locked_inputs python3 -B ci/prepare-sdk-inputs.py "$inputs"
profile="$inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
quiet resolved_profile python3 - "$profile" <<'PY'
import json,sys
from pathlib import Path
p=Path(sys.argv[1]); assert p.is_file() and not p.is_symlink()
d=json.loads(p.read_bytes())
assert (d["id"],d["inheritsFrom"],d["mainClass"])==("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher")
a=d["arguments"]["game"];assert any(a[i:i+2]==["--fml.neoForgeVersion","21.1.267"] for i in range(len(a)))
PY
hmc="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$hmc" \
  a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
mek="$home/Mekanism-1.21.1-10.7.19.85.jar"
get https://cdn.modrinth.com/data/Ce6I4WUE/versions/5KzzycBT/Mekanism-1.21.1-10.7.19.85.jar "$mek" \
  004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43
quiet frozen_product env CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
maven="$inputs/mc/libraries/org/apache/maven/maven-artifact/3.8.5/maven-artifact-3.8.5.jar"
product=worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar
quiet owner_physical_witness python3 -B "$qa/materialize.py" --product "$root/build/$product" \
  --inputs "$inputs" --mek "$mek" --maven "$maven" --game "$game"

witness="$game/mods/craftai-locator-owner-physical-witness.jar"
printf '%s  %s\n' e49c66f4b804b122427adcb55c1d80fb7f112012d7d702252eebb3548ca863a2 "$game/mods/$product" | sha256sum --check --strict --status
printf '%s  %s\n' 494f7955f41360376c74446020072daeeb209acdf2ed3e9d454cc8d2b3ea01ca "$witness" | sha256sum --check --strict --status
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"
hmc_java="$(realpath "$JAVA_HOME_25_X64/bin/java")"
export JAVA_HOME="$(realpath "$JAVA_HOME")"
quiet stock_profile_runtime env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
(set -o noclobber; printf 'owner-r2 %s\n' "$run" > "$home/launch.private")
printf '%s\n' 'STAGE one_private_xvfb_owner_physical_client'
# The supervisor has a 360s internal budget; the outer guard includes teardown.
if env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true \
  timeout --kill-after=15s 390s xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset -nolisten tcp" \
  python3 -B "$qa/run_display.py" "$home" "$profile" "$hmc_java" "$run" \
  >"$home/owner-display.private" 2>&1; then
  python3 -B "$qa/verify_scope.py" "$game" "$run"
else
  # No raw output is shared. At most one exact allowlisted diagnostic line is reconstructed.
  python3 -B "$qa/stage_diag.py" "$home/owner-display.private"
  # Only exact known fingerprints, never private stdout, paths, input events or logs.
  if grep -qx 'FAIL owner_physical_window_or_input' "$home/owner-display.private"; then
    printf '%s\n' 'FAIL owner_physical_window_or_input' >&2
  elif grep -qx 'FAIL owner_physical_closed_scope_receipt' "$home/owner-display.private"; then
    printf '%s\n' 'FAIL owner_physical_closed_scope_receipt' >&2
  elif grep -qx 'OWNER_PHYSICAL_FAILED server_gate' "$home/native-client.private" 2>/dev/null; then
    printf '%s\n' 'FAIL owner_physical_game_server_gate' >&2
  elif grep -qx 'OWNER_PHYSICAL_FAILED stop_gate' "$home/native-client.private" 2>/dev/null; then
    printf '%s\n' 'FAIL owner_physical_game_stop_gate' >&2
  else
    printf '%s\n' 'FAIL owner_physical_launcher_or_closeout' >&2
  fi
  exit 1
fi
