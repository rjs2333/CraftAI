#!/usr/bin/env bash
# Runs only in the upstream-supported no-login CI mode, never in a user launcher.
set -euo pipefail
umask 077
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_REF:-}" = refs/heads/feature/atm-powah-orb-live
test "${CRAFTAI_POWAH_LUA:-}" = explicit-powah-orb-cases
test -n "${RUNNER_TEMP:-}"
test -x "${JAVA_HOME_21_X64:?missing Java 21}/bin/java"
test -x "${JAVA_HOME_25_X64:?missing Java 25}/bin/java"
command -v xvfb-run >/dev/null
export JAVA_HOME="$JAVA_HOME_21_X64"
export PATH="$JAVA_HOME/bin:$PATH"
export LIBGL_ALWAYS_SOFTWARE=1
root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
cd "$root"
home=$(mktemp -d "$RUNNER_TEMP/craftai-powah-orb.XXXXXXXX")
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
  if ! { curl --proto '=https' --proto-redir '=https' --fail --silent --show-error --location --retry 2 --max-time 90 "$1" -o "$2" &&
    echo "$3  $2" | sha256sum --strict -c -; } >>"$home/bootstrap-private.log" 2>&1; then
    printf 'FAIL locked_download_or_digest\n' >&2
    exit 1
  fi
}
quiet_step() {
  code=$1; shift
  if ! "$@" >"$home/$code-private.log" 2>&1; then
    printf 'FAIL %s\n' "$code" >&2
    exit 1
  fi
  printf 'PASS %s\n' "$code"
}
hmc="$home/headlessmc.jar"
get https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar "$hmc"   a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a
mine=mineai-0.1.4-neoforge-1.21.1.jar
get "https://github.com/ailiujiarui/MineAI/releases/download/v0.1.4-1.21.1/$mine" "$inputs/game/mods/$mine"   192af40b070bc8be9b20e447efeffa1115a066b3d5bb7dc2b50544f648f46969
for pin in   "8011/715 Powah-6.2.10.jar 0e604a7356111c1dd44a00ea42fc1aa960d9faeb978261349df1138fcee4d0b4"   "5729/127 cloth-config-15.0.140-neoforge.jar 65e722e0d98431a07c45f8bdd8d529a217cc8c175fde1740248bd5c1b4f3c0d4"   "9366/366 guideme-21.1.22.jar 108337ff98c706b18ed2fbec077b3337ba72c08f8b46a273534886280e89ef0d"; do
  read -r file name digest <<< "$pin"
  get "https://mediafilez.forgecdn.net/files/$file/$name" "$game/mods/$name" "$digest"
done
printf 'PASS three_official_atm10_87_mod_pins\n'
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
  printf 'FAIL official_neoforge_installation\n' >&2
  exit 1
fi
profile="$mc/versions/neoforge-21.1.267/neoforge-21.1.267.json"
quiet_step official_client_profile python3 - "$profile" <<'PY_PROFILE'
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
quiet_step runtime_preflight timeout 8m "$hmc_java" -jar "$hmc" launch --dry-run --target version-file "$profile"

# Use only downloaded runtime JARs matching the existing public CraftAI dependency manifest.
# A transformed runner JAR with a different hash is a blocked preflight, not a relaxed pin.
while read -r _ relative; do
  [[ "$relative" == mc/* ]] || continue
  if ! install -D -m 0600 "$mc/${relative#mc/}" "$inputs/$relative" >>"$home/bootstrap-private.log" 2>&1; then
    printf 'FAIL pinned_runtime_input\n' >&2
    exit 1
  fi
done < dependencies.sha256
quiet_step full_product_build env CRAFTAI_INPUTS="$inputs" ./check
quiet_step mineai_profile_copy install -m 0600 "$inputs/game/mods/$mine" "$game/mods/$mine"
quiet_step adapter_profile_copy install -m 0600 build/worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar "$game/mods/"
quiet_step native_witness_compilation python3 -B qa/powah-orb/build.py "$inputs" "$game/mods"
test ! -e "$game/saves"
test ! -e "$game/servers.dat"

# Match the successful native .267 no-key entry point. No inherited connector,
# proxy or provider credentials in the launcher environment.
jvm="-Djava.awt.headless=true -Dcraftai.live.game=$game -Dcraftai.live.run=$run -Dcraftai.live.mode=powah_orb_read -Xmx3G"
launch_env=(env -i HOME="$home" PATH="$PATH" JAVA_HOME="$JAVA_HOME" HMC_FILES_LOCATION="$HMC_FILES_LOCATION"
            LIBGL_ALWAYS_SOFTWARE=1 LANG=C.UTF-8 "GITHUB_ACTIONS=$GITHUB_ACTIONS")
[[ ${CI:-} != true ]] || launch_env+=(CI=true)
printf 'powah-orb phase=launcher_started\n'
if "${launch_env[@]}" timeout 5m xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" \
   "$hmc_java" -Dhmc.xvfb.check=true -jar "$hmc" launch --offline --target version-file \
   --jvm "$jvm" "$profile" > "$home/client-console.log" 2>&1; then
  python3 -B qa/powah-orb/startup_diagnostics.py "$home/client-console.log" --outcome closed
  python3 -B qa/powah-orb/verify.py "$game" "$run"
else
  status=$?
  if [[ "$status" == 124 ]]; then outcome=timeout; else outcome=launcher_failed; fi
  python3 -B qa/powah-orb/startup_diagnostics.py "$home/client-console.log" --outcome "$outcome" >&2
  python3 -B qa/powah-orb/verify.py "$game" "$run" --diagnose >&2 || true
  printf 'FAIL exact_client_did_not_close\n' >&2
  exit "$status"
fi
