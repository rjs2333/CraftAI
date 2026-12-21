#!/usr/bin/env bash
# Final, keyless adapter for one allowlisted QA profile.
set -euo pipefail
umask 077
refuse() { printf 'FAIL adapter_%s\n' "$1" >&2; exit 1; }
[[ "${GITHUB_ACTIONS:-}" == true ]] || refuse actions_only
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted ]] || refuse github_hosted
[[ "${GITHUB_REPOSITORY:-}" == rjs2333/CraftAI ]] || refuse repository
[[ "${GITHUB_REPOSITORY_ID:-}" == 1504035015 ]] || refuse repository_id
[[ "${GITHUB_REF:-}" == refs/heads/qa/workshop-268-ars-skillforge-one-world-r2 ]] || refuse ref
[[ "${GITHUB_EVENT_NAME:-}" == push ]] || refuse event
[[ "${GITHUB_RUN_ATTEMPT:-}" == 1 ]] || refuse attempt
[[ "${CRAFTAI_WORKSHOP_ONE_SHOT:-}" == workshop-268-ars-skillforge-session-v4 ]] || refuse opt_in
[[ "$#" == 0 ]] || refuse args
qa=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
[[ "${CRAFTAI_WORKSHOP_QA_ROOT:-}" == "$qa" ]] || refuse qa_dir
root=$(cd "$qa/../.." && pwd -P)
head=$(git -C "$root" rev-parse HEAD) || refuse revision
python3 -B "$qa/event_gate.py" "${GITHUB_EVENT_PATH:-}" "$head" || refuse creation_gate
python3 -B "$qa/event_gate.py" --checkout "$root" "$head" shared || refuse checkout_boundary
home="${HOME:-}"
[[ "${RUNNER_TEMP:-}" =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse runner_tmp
tmp=$(realpath -e -- "$RUNNER_TEMP") || refuse runner_tmp
[[ "$home" =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse home
[[ "$home" == "$tmp"/craftai-workshop-268.* ]] || refuse home
[[ "$home" == "$(realpath -e -- "$home")" ]] || refuse home
[[ "${HMC_FILES_LOCATION:-}" == "$home/hmc" ]] || refuse hmc_home
[[ -d "$HMC_FILES_LOCATION" ]] || refuse hmc_home
[[ ! -L "$HMC_FILES_LOCATION" ]] || refuse hmc_home
[[ -f "$HMC_FILES_LOCATION/config.properties" ]] || refuse config
[[ ! -L "$HMC_FILES_LOCATION/config.properties" ]] || refuse config
[[ "${WORKSHOP_CLIENT_PROFILE:-}" == "$home/inputs/mc/versions/neoforge-21.1.268/neoforge-21.1.268.json" ]] || refuse profile
[[ -f "$WORKSHOP_CLIENT_PROFILE" ]] || refuse profile
[[ "$WORKSHOP_CLIENT_PROFILE" == "$(realpath -e -- "$WORKSHOP_CLIENT_PROFILE")" ]] || refuse profile
[[ "${WORKSHOP_HMC_JAR:-}" == "$home/headlessmc.jar" ]] || refuse hmc_jar
[[ -f "$WORKSHOP_HMC_JAR" ]] || refuse hmc_jar
[[ ! -L "$WORKSHOP_HMC_JAR" ]] || refuse hmc_jar
sha=$(sha256sum -- "$WORKSHOP_HMC_JAR") || refuse hmc_jar
[[ "${sha%% *}" == a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a ]] || refuse hmc_digest
game="$home/stage/game"
[[ "${CRAFTAI_SHARED_GAME:-}" == "$game" ]] || refuse game_dir
[[ -d "$game" ]] || refuse game_dir
[[ "$game" == "$(realpath -e -- "$game")" ]] || refuse game_dir
[[ -f "$game/.craftai-shared-launch.lock" ]] || refuse not_staged
[[ ! -L "$game/.craftai-shared-launch.lock" ]] || refuse not_staged
[[ "$(readlink -- "/proc/$$/fd/9")" == "$game/.craftai-shared-launch.lock" ]] || refuse not_staged
[[ "${CRAFTAI_SHARED_RUN:-}" =~ ^[a-f0-9]{16}$ ]] || refuse run_id
flags="-Dcraftai.live.game=$game -Dcraftai.live.run=$CRAFTAI_SHARED_RUN -Dcraftai.live.mode=workshop_268_readonly -Dcraftai.live.wave.trace=true -Dcraftai.live.mek_heat_fixture=true -Dcraftai.live.ars_source_fixture=true"
[[ "${CRAFTAI_SHARED_JVM_FLAGS:-}" == "$flags" ]] || refuse launch_flags
[[ -n "${JAVA_HOME_21_X64:-}" ]] || refuse jdk21
[[ -x "$JAVA_HOME_21_X64/bin/java" ]] || refuse jdk21
[[ -n "${JAVA_HOME_25_X64:-}" ]] || refuse jdk25
[[ -x "$JAVA_HOME_25_X64/bin/java" ]] || refuse jdk25
# Deliberately do not carry GitHub/connectors/model credentials, BASH_ENV, or user config.
exec env -i HOME="$home" PATH="$JAVA_HOME_21_X64/bin:/usr/bin:/bin"     JAVA_HOME="$JAVA_HOME_21_X64" HMC_FILES_LOCATION="$HMC_FILES_LOCATION"     LANG=C.UTF-8 LIBGL_ALWAYS_SOFTWARE=1 GITHUB_ACTIONS=true CI=true     xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset"     "$JAVA_HOME_25_X64/bin/java" -Dhmc.xvfb.check=true -jar "$WORKSHOP_HMC_JAR" launch --offline     --target version-file --jvm "-Djava.awt.headless=true -Xmx4G $flags" "$WORKSHOP_CLIENT_PROFILE"
