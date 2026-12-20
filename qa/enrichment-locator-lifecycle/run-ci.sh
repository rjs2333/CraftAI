#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${JAVA_HOME_21_X64:?}" "${JAVA_HOME_25_X64:?}" "${RUNNER_TEMP:?}"
export JAVA_HOME="$JAVA_HOME_21_X64" PATH="$JAVA_HOME_21_X64/bin:$PATH"
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_REF:-}" = refs/heads/qa/mekanism-enrichment-locator-lua-live
test "${GITHUB_RUN_ATTEMPT:-}" = 1
test "${GITHUB_EVENT_NAME:-}" = push
test "${CRAFTAI_LOCATOR_ONE_SHOT:-}" = explicit-locator-lua-lifecycle-v1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
base=acf50de952bb4f19b16d23b720ffbe4484fe749e
base_tree=ec7aa2713341ac76094b8f5d6e807d75bfb14344
test "$(git show -s --format=%P HEAD)" = "$base"
test "$(git rev-parse "${base}^{tree}")" = "$base_tree"
test "$(git rev-parse HEAD)" = "${GITHUB_SHA:?}"
while IFS= read -r name; do
  case "$name" in qa/enrichment-locator-lifecycle/*|.github/workflows/mekanism-enrichment-locator-lua-live.yml) ;; *) exit 2 ;; esac
done < <(git diff --name-only "$base" HEAD)
qa="$root/qa/enrichment-locator-lifecycle"
home=$(mktemp -d "$RUNNER_TEMP/locator-native.XXXXXXXX")
trap 'rm -rf -- "$home"' EXIT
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
quiet locator_witness python3 -B "$qa/materialize.py" --product "$root/build/$product" \
  --inputs "$inputs" --mek "$mek" --maven "$maven" --game "$game"
witness="$game/mods/craftai-locator-native-witness.jar"
printf '%s  %s\n' 919f495f4b02eebdc0d001421f01dec5b19eb106625c92b710fdc068e2068310 "$game/mods/$product" \
  | sha256sum --check --strict --status
printf '%s  %s\n' 98ebbc32c04f2ca6971b8325b69c6713bc27f71706efde3a3c09ccdffbaece18 "$witness" \
  | sha256sum --check --strict --status
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"
hmc_java="$JAVA_HOME_25_X64/bin/java"
quiet stock_profile_runtime env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"
test ! -e "$game/saves"
test ! -L "$game/saves"
test ! -e "$game/servers.dat"
test ! -L "$game/servers.dat"
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
printf '%s\n' 'STAGE one_native_locator_client'
if env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LIBGL_ALWAYS_SOFTWARE=1 LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout 5m \
  xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" "$hmc_java" -Dhmc.xvfb.check=true \
  -jar "$hmc" launch --offline --target version-file \
  --jvm "-Djava.awt.headless=true -Xmx3G -Dcraftai.live.game=$game -Dcraftai.live.run=$run -Dcraftai.live.mode=enrichment_locator_lifecycle -Dcraftai.live.locator.explicit=true -Dcraftai.learning.enrichment.lua=true -Dcraftai.locator.lifecycle.qa=true" \
  "$profile" >"$home/native-client.private" 2>&1; then
  python3 -B "$qa/verify_save.py" "$game" "$run"
else
  code=$?
  printf 'FAIL native_locator_launcher_exit_%d\n' "$code" >&2
  exit "$code"
fi
