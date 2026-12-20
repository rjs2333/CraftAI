#!/usr/bin/env bash
# Runs only in the upstream-supported no-login CI mode, never in a user launcher.
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test -n "${RUNNER_TEMP:-}"
test -x "${JAVA_HOME_21_X64:?missing Java 21}/bin/java"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
export JAVA_HOME="$JAVA_HOME_21_X64"
export PATH="$JAVA_HOME/bin:$PATH"
export LIBGL_ALWAYS_SOFTWARE=1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
home=$(mktemp -d "$RUNNER_TEMP/craftai-mekanism.XXXXXXXX")
run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
export HOME="$home"
export HMC_FILES_LOCATION="$home/hmc"
game="$home/game"
mc="$home/mc"
inputs="$home/inputs"
mkdir -p "$HMC_FILES_LOCATION" "$game/mods" "$mc" "$inputs/game/mods"
cat > "$HMC_FILES_LOCATION/config.properties" <<CONFIG
hmc.java.versions=$JAVA_HOME
hmc.files.game=$game
hmc.files.game-for-each-version=false
hmc.files.mc=$mc
hmc.files.mc-detect=false
hmc.jline.enabled=false
hmc.launcher.crash-report-watcher=true
CONFIG
printf 'onboardAccessibility:false\npauseOnLostFocus:false\n' > "$game/options.txt"

get() {
  curl --proto '=https' --fail --silent --show-error --location --retry 2 --max-time 90 "$1" -o "$2"
  echo "$3  $2" | sha256sum --strict -c -
}
hmc="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$hmc"   a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
mine=mineai-0.1.4-neoforge-1.21.1.jar
get "https://github.com/ailiujiarui/MineAI/releases/download/v0.1.4-1.21.1/$mine" "$inputs/game/mods/$mine"   192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969
mek=Mekanism-1.21.1-10.7.19.85.jar
get "https://cdn.modrinth.com/data/Ce6I4WUE/versions/5KzzycBT/$mek" "$game/mods/$mek"   004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43

hmc_java="$JAVA_HOME_25_X64/bin/java"
timeout 4m "$hmc_java" -jar "$hmc" version install neoforge 1.21.1 21.1.267
profile=$(python3 - "$mc" <<'PY'
from pathlib import Path
import json, sys
versions = Path(sys.argv[1]) / "versions"
chosen = []
for p in versions.glob("*/*.json"):
    if p.is_symlink() or "21.1.267" not in p.stem:
        continue
    data = json.loads(p.read_text())
    if data.get("id") == p.stem and data.get("inheritsFrom") == "1.21.1" and data.get("mainClass"):
        chosen.append(p)
if len(chosen) != 1:
    raise SystemExit("Cannot identify exactly one independently installed .267 client profile")
print(chosen[0])
PY
)
timeout 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"

# Use only downloaded runtime JARs matching the existing public CraftAI dependency manifest.
# A transformed runner JAR with a different hash is a blocked preflight, not a relaxed pin.
while read -r _ relative; do
  [[ "$relative" == mc/* ]] || continue
  install -D -m 0600 "$mc/${relative#mc/}" "$inputs/$relative"
done < dependencies.sha256
CRAFTAI_INPUTS="$inputs" ./check
install -m 0600 "$inputs/game/mods/$mine" "$game/mods/$mine"
install -m 0600 build/worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar "$game/mods/"
python3 -B qa/mekanism/build.py "$inputs" "$mc" "$game/mods"
test ! -e "$game/saves"
test ! -e "$game/servers.dat"

# Route matches upstream MC-Runtime-Test's Xvfb launch, but targets the pinned version file.
# No player credentials, account edits, server address, public port or hosted action token is used.
if timeout 5m xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset"   "$hmc_java" -Dhmc.xvfb.check=true -jar "$hmc" launch --offline   --target version-file --jvm "-Djava.awt.headless=true -Dcraftai.live.game=$game -Dcraftai.live.run=$run -Xmx3G"   "$profile" > "$home/client-console.log" 2>&1; then
  python3 -B qa/mekanism/verify_save.py "$game" "$run"
else
  status=$?
  printf 'Exact fixture client did not close normally (exit %s); no result credited.\n' "$status" >&2
  exit "$status"
fi
