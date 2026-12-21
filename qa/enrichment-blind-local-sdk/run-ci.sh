#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${JAVA_HOME_21_X64:?}" "${JAVA_HOME_25_X64:?}" "${RUNNER_TEMP:?}"
export JAVA_HOME="$JAVA_HOME_21_X64" PATH="$JAVA_HOME_21_X64/bin:$PATH"
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
entry="$root/qa/enrichment-blind-local-sdk"
previous="$root/qa/enrichment-owner-profile"
profile_src="$root/profiles/enrichment-owner-267"
python3 -B "$entry/checkout_gate.py" github-gate
home=$(mktemp -d "$RUNNER_TEMP/blind-local-sdk-r1.XXXXXXXX")
cleanup() {
  case "$home" in "$RUNNER_TEMP"/blind-local-sdk-r1.*) rm -rf -- "$home" ;; *) return 1 ;; esac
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
quiet locked_inputs timeout --kill-after=15s 8m python3 -B ci/prepare-sdk-inputs.py "$inputs"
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
quiet profile_test_runtime timeout --kill-after=15s 4m python3 -B "$previous/prepare_runtime_tests.py" "$inputs"
maven="$inputs/mc/libraries/org/apache/maven/maven-artifact/3.8.5/maven-artifact-3.8.5.jar"
product="$home/craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar"
quiet frozen_production_profile timeout --kill-after=15s 7m python3 -B "$profile_src/build_profile.py" --inputs "$inputs" \
    --test-runtime "$inputs/mc/libraries" --mek "$mek" --maven "$maven" --output "$product"
quiet observation_only_witness timeout --kill-after=15s 4m python3 -B "$entry/build_fixture.py" --product "$product" \
    --inputs "$inputs" --mek "$mek" --maven "$maven" --stage "$game"

printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"
hmc_java="$(realpath "$JAVA_HOME_25_X64/bin/java")"
export JAVA_HOME="$(realpath "$JAVA_HOME")"
quiet stock_profile_runtime env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true timeout --kill-after=15s 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
(set -o noclobber; printf 'blind-local-sdk-r1 %s\n' "$run" > "$home/run.private")
printf '%s\n' 'STAGE one_private_xvfb_blind_local_sdk'
if env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true \
  RUNNER_TEMP="$RUNNER_TEMP" CRAFTAI_BLIND_LOCAL_FIXTURE_GATE=review-single-world-blind-local-sdk-r1 \
  timeout --kill-after=15s 350s xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset -nolisten tcp" \
  python3 -B "$entry/run_disposable.py" "$home" "$profile" "$hmc_java" "$run" \
  >"$home/owner-seam-display.private" 2>&1; then
  # Supervisor already binds exclusive native process/key evidence and closed save.
  # A second read is independent of its in-process closeout, and prints only fixed schema fields.
  python3 -B - "$entry" "$game" "$run" <<'PY_CLOSE'
import json, sys
from pathlib import Path
sys.path.insert(0,sys.argv[1])
from closeout import closeout
try: print(json.dumps(closeout(Path(sys.argv[2]),sys.argv[3]),sort_keys=True,separators=(",",":")))
except Exception: raise SystemExit("FAIL blind_local_sdk_independent_closeout") from None
PY_CLOSE
else
  python3 -B "$entry/run_disposable.py" diagnose "$home/owner-seam-display.private"
  printf '%s\n' 'FAIL blind_local_sdk_review' >&2
  exit 1
fi
