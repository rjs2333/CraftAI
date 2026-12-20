#!/usr/bin/env bash
# Runs only in the upstream-supported no-login CI mode, never in a user launcher.
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test -n "${RUNNER_TEMP:-}"
test -x "${JAVA_HOME_21_X64:?missing Java 21}/bin/java"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
mode="${CRAFTAI_LIVE_MODE:-normal}"
case "$mode" in normal|suite|recipe_pair) ;; *) exit 2 ;; esac
export JAVA_HOME="$JAVA_HOME_21_X64"
export PATH="$JAVA_HOME/bin:$PATH"
export LIBGL_ALWAYS_SOFTWARE=1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
home=$(mktemp -d "$RUNNER_TEMP/craftai-mekanism.XXXXXXXX")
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

# HeadlessMc's Prism index did not resolve this exact build. Install the immutable
# Mojang base and official NeoForge client profile instead, then launch only that file.
vanilla="$mc/versions/1.21.1"
mkdir -p "$vanilla"
get https://piston-meta.mojang.com/v1/packages/467f556e32880aa59b8eb2d209e83d96202cf94a/1.21.1.json \
  "$vanilla/1.21.1.json" 1f5f480e653e64eef1a7b68641b7c28dbf3b2a7f2884847a9058c21a7919d991
get https://piston-data.mojang.com/v1/objects/30c73b1c5da787909b2f73340419fdf13b9def88/client.jar \
  "$vanilla/1.21.1.jar" 499f6897d1837516680f3114072d8106e11c9adcd933fe5cf051b551089b0c99
installer="$home/neoforge-21.1.267-installer.jar"
get https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.267/neoforge-21.1.267-installer.jar \
  "$installer" 25bbe66e82205abeccdfd23bdac61e6a8e9ff1333885f3c9f31d392a5ec97e60
# Fresh launcher profile metadata, not an account DB, auth flag or user profile.
printf '%s\n' '{"profiles":{}}' > "$mc/launcher_profiles.json"
if ! (cd "$home" && timeout 7m "$JAVA_HOME/bin/java" -jar "$installer" --install-client "$mc") \
  > "$home/official-install.log" 2>&1; then
  printf 'Official NeoForge .267 installation failed; no client started.\n' >&2
  grep -m 4 -E 'UnknownHostException:|Failed to run processor:|Failed to download|There was an error' \
    "$home/official-install.log" >&2 || true
  exit 1
fi
profile="$mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
python3 - "$profile" <<'PY_PROFILE'
from pathlib import Path
import json, sys
p = Path(sys.argv[1])
if not p.is_file() or p.is_symlink():
    raise SystemExit("Official .267 installer did not create the pinned resolved client profile")
data = json.loads(p.read_text())
expected = ["--fml.neoForgeVersion", "21.1.267"]
game = data.get("arguments", {}).get("game", [])
if (data.get("id"), data.get("inheritsFrom"), data.get("mainClass")) != (
    "neoforge-21.1.267", "1.21.1", "cpw.mods.bootstraplauncher.BootstrapLauncher"
) or not any(game[i:i + 2] == expected for i in range(len(game))):
    raise SystemExit("Official installer profile does not target client NeoForge .267 / Minecraft 1.21.1")
print("PASS official .267 client profile metadata")
PY_PROFILE
hmc_java="$JAVA_HOME_25_X64/bin/java"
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

launch_case() {
  local lane="$1" isolated_game="$2" status run
  test ! -e "$isolated_game/saves"
  test ! -e "$isolated_game/servers.dat"
  run=$(python3 -c 'import secrets; print(secrets.token_hex(8))')
  # Route matches upstream MC-Runtime-Test's Xvfb launch, but targets the pinned version file.
  # No player credentials, account edits, server address, public port or hosted action token is used.
  if timeout 5m xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" \
    "$hmc_java" -Dhmc.xvfb.check=true -jar "$hmc" launch --offline --target version-file \
    --jvm "-Djava.awt.headless=true -Dcraftai.live.game=$isolated_game -Dcraftai.live.run=$run -Dcraftai.live.mode=$lane -Xmx3G" \
    "$profile" > "$home/client-$lane.log" 2>&1; then
    python3 -B qa/mekanism/verify_save.py "$isolated_game" "$run" --mode "$lane"
  else
    status=$?
    printf 'Exact fixture client did not close normally (exit %s); no result credited.\n' "$status" >&2
    exit "$status"
  fi
}

if [[ "$mode" == recipe_pair ]]; then
  clean_game="$home/game-pair-clean"
  mkdir -m 0700 "$clean_game" "$clean_game/mods"
  install -m 0600 "$game/options.txt" "$clean_game/options.txt"
  install -m 0600 "$game/mods/"*.jar "$clean_game/mods/"
  launch_case recipe_base "$game"
  python3 - "$HMC_FILES_LOCATION/config.properties" "$game" "$clean_game" <<'PY_GAME'
from pathlib import Path
import sys
p = Path(sys.argv[1])
old, new = ("hmc.files.game=" + value + "\n" for value in sys.argv[2:])
data = p.read_text()
if data.count(old) != 1:
    raise SystemExit("disposable HeadlessMC profile did not target the exact original game directory")
p.write_text(data.replace(old,new))
PY_GAME
  launch_case recipe_swap "$clean_game"
  printf 'PASS two independently saved .267 qualification worlds; model requests = 0.\n'
else
  launch_case "$mode" "$game"
fi
