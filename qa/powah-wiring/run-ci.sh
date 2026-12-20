#!/usr/bin/env bash
# Adopt the already qualified official .267 thin-client profile, CI mode only.
set -euo pipefail
umask 077
export JAVA_HOME="${JAVA_HOME_21_X64:?missing Java 21}"
export PATH="$JAVA_HOME/bin:$PATH"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
test "${GITHUB_ACTIONS:-}" = true && test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_EVENT_NAME:-}" = push && test "${GITHUB_RUN_ATTEMPT:-}" = 1
test "${GITHUB_REF:-}" = refs/heads/qa/powah-wiring-native-support-v3
test "${CRAFTAI_WIRING_QA:-}" = physical-wire-ab-v3
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
qa="$root/qa/powah-wiring"
cd "$root"
python3 - "${GITHUB_EVENT_PATH:?}" "${GITHUB_SHA:?}" <<'PY'
import json,sys
with open(sys.argv[1]) as f: e=json.load(f)
assert e.get("created") is True and e.get("deleted") is False
assert e.get("before")=="0"*40 and e.get("after")==sys.argv[2]
assert e.get("ref")=="refs/heads/qa/powah-wiring-native-support-v3"
PY
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
test "$(git rev-parse HEAD^)" = f27fabd71c34bed4b0c867e3eb8d7326d34392d5
git diff --name-status HEAD^ HEAD | awk -F '\t' '
$1 != "A" || ($2 != ".github/workflows/powah-wiring-one-world.yml" && $2 !~ /^qa\/powah-wiring\/.*\.(py|sh|md|java|toml)$/) { bad=1 }
END { exit !(NR>0 && !bad) }'
home=$(mktemp -d "${RUNNER_TEMP:?}/powah-wiring.XXXXXXXX")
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
quiet official_sdk_pins python3 -B ci/prepare-sdk-inputs.py "$inputs"
profile="$inputs/mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
quiet official_profile python3 - "$profile" <<'PY'
import json,sys
from pathlib import Path
p=Path(sys.argv[1]);assert p.is_file() and not p.is_symlink()
d=json.loads(p.read_bytes())
assert (d["id"],d["inheritsFrom"],d["mainClass"])==("neoforge-21.1.267","1.21.1","cpw.mods.bootstraplauncher.BootstrapLauncher")
a=d["arguments"]["game"];assert any(a[i:i+2]==["--fml.neoForgeVersion","21.1.267"] for i in range(len(a)))
PY
hmc="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$hmc" \
  a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
get https://mediafilez.forgecdn.net/files/8011/715/Powah-6.2.10.jar "$game/mods/Powah-6.2.10.jar" \
  0e604a7356111c1dd44a00ea42fc1aa960d9faeb978261349df1138fcee4d0b4
get https://mediafilez.forgecdn.net/files/5729/127/cloth-config-15.0.140-neoforge.jar "$game/mods/cloth-config-15.0.140-neoforge.jar" \
  65e722e0d98431a07c45f8bdd8d529a217cc8c175fde1740248bd5c1b4f3c0d4
get https://mediafilez.forgecdn.net/files/9366/366/guideme-21.1.22.jar "$game/mods/guideme-21.1.22.jar" \
  108337ff98c706b18ed2fbec077b3337ba72c08f8b46a273534886280e89ef0d
printf 'PASS three_pinned_powah_runtime_mods\n'
quiet native_mount_bytecode python3 -B "$qa/audit-native-mount.py" "$game/mods/Powah-6.2.10.jar"
clean=(env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION"
       LANG=C.UTF-8 LIBGL_ALWAYS_SOFTWARE=1 GITHUB_ACTIONS=true CI=true)
hmc_java="$JAVA_HOME_25_X64/bin/java"
quiet runtime_dry_run "${clean[@]}" timeout 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"
quiet frozen_wave1_build env CRAFTAI_INPUTS="$inputs" timeout 7m ./check all
grep -Fx 'PASS sdk suite CombinedAdapterLuaTest' "$home/frozen_wave1_build-private.log"
product=worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar
install -m 0600 "build/$product" "$game/mods/"
install -m 0600 "$inputs/game/mods/mineai-0.1.4-neoforge-1.21.1.jar" "$game/mods/"
quiet source_only_wiring_compilation python3 -B "$qa/build.py" "$inputs" "$game/mods"
quiet fresh_save_gate_controls bash "$qa/test-fresh-save-gate.sh"
quiet synthetic_native_closeout_controls python3 -B "$qa/test-closeout.py"
expected_witness=22e12d298fb560be78e26a9c42f7ac804a1f6cf181fb0aa8983882298c37b500
printf '%s  %s\n' "$expected_witness" "$game/mods/craftai-powah-wiring-witness.jar" | sha256sum --check --status
test "$(find "$game/mods" -maxdepth 1 -type f | wc -l)" = 6
test ! -e "$game/saves" && test ! -L "$game/saves" && test ! -e "$game/servers.dat" && test ! -L "$game/servers.dat"
printf 'STAGE one_native_powah_client\n'
jvm="-Djava.awt.headless=true -Dcraftai.live.game=$game -Dcraftai.live.run=$run -Dcraftai.live.mode=powah_wiring -Dcraftai.live.wiring.trace=true -Xmx3G"
if ! "${clean[@]}" timeout 12m xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" \
  "$hmc_java" -Dhmc.xvfb.check=true -jar "$hmc" launch --offline --target version-file \
  --jvm "$jvm" "$profile" > "$home/client-console.private.log" 2>&1; then
  python3 -B "$qa/diagnose.py" "$home/client-console.private.log"
  printf 'FAIL wiring_client_did_not_close_normally\n'
  exit 1
fi
python3 -B "$qa/diagnose.py" "$home/client-console.private.log"
python3 -B "$qa/verify.py" "$game" "$run"
