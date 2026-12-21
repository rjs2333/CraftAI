#!/usr/bin/env bash
# This is a staged QA script, never a general-purpose launcher.
set -euo pipefail
umask 077
refuse() { printf 'FAIL private_%s\n' "$1" >&2; exit 1; }
[[ "${GITHUB_ACTIONS:-}" == true ]] || refuse actions_only
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted ]] || refuse github_hosted
[[ "${GITHUB_REPOSITORY:-}" == rjs2333/CraftAI ]] || refuse repository
[[ "${GITHUB_REPOSITORY_ID:-}" == 1504035015 ]] || refuse repository_id
[[ "${GITHUB_REF:-}" == refs/heads/qa/workshop-268-ars-skillforge-one-world-r2 ]] || refuse ref
[[ "${GITHUB_EVENT_NAME:-}" == push ]] || refuse event
[[ "${GITHUB_RUN_ATTEMPT:-}" == 1 ]] || refuse attempt
[[ "${CRAFTAI_WORKSHOP_ONE_SHOT:-}" == workshop-268-ars-skillforge-session-v4 ]] || refuse opt_in
[[ "$#" == 4 ]] || refuse args
game=$1
run=$2
[[ "$3" == -- ]] || refuse args
[[ "$run" =~ ^[a-f0-9]{16}$ ]] || refuse run_id
qa="${CRAFTAI_WORKSHOP_QA_ROOT:-}"
[[ "$qa" =~ ^/[A-Za-z0-9._/-]+/qa/workshop-268-live$ ]] || refuse qa_dir
[[ "$qa" == "$(realpath -e -- "$qa")" ]] || refuse qa_dir
root=$(cd "$qa/../.." && pwd -P)
head=$(git -C "$root" rev-parse HEAD) || refuse revision
python3 -B "$qa/event_gate.py" "${GITHUB_EVENT_PATH:-}" "$head" || refuse creation_gate
python3 -B "$qa/event_gate.py" --checkout "$root" "$head" shared || refuse checkout_boundary
adapter="$qa/launch-adapter.sh"
[[ "$4" == "$adapter" ]] || refuse adapter
[[ -x "$adapter" ]] || refuse adapter
[[ ! -L "$adapter" ]] || refuse adapter
here=$(cd "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
[[ "${RUNNER_TEMP:-}" =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse runner_tmp
tmp=$(realpath -e -- "$RUNNER_TEMP") || refuse runner_tmp
[[ "$here" =~ ^/[A-Za-z0-9._/-]+$ ]] || refuse stage
[[ "$here" == "$tmp"/craftai-workshop-268.*/stage ]] || refuse stage
[[ "$game" == "$here/game" ]] || refuse profile
[[ -d "$game" ]] || refuse profile
[[ "$game" == "$(realpath -e -- "$game")" ]] || refuse profile
[[ -d "$game/mods" ]] || refuse mods
[[ ! -L "$game/mods" ]] || refuse mods
for f in saves servers.dat craftai-wave-private.jsonl .craftai-shared-launch.lock shared-client-console.private.log; do
    [[ ! -e "$game/$f" ]] || refuse nonempty_profile
    [[ ! -L "$game/$f" ]] || refuse nonempty_profile
done
# Lock then perform one start, with no retries; noclobber also blocks a symlink race.
set -o noclobber
(
    flock -n 9 || refuse already_locked
    python3 -B "$here/check-staged-mods.py" "$game/mods" || refuse staged_mods
    export CRAFTAI_SHARED_GAME="$game" CRAFTAI_SHARED_RUN="$run"
    export CRAFTAI_SHARED_JVM_FLAGS="-Dcraftai.live.game=$game -Dcraftai.live.run=$run -Dcraftai.live.mode=workshop_268_readonly -Dcraftai.live.wave.trace=true -Dcraftai.live.mek_heat_fixture=true -Dcraftai.live.ars_source_fixture=true"
    python3 -B "$qa/client_session.py" "$adapter" "$game/shared-client-console.private.log" \
        "$here/../.client-session-quiet" || refuse client_did_not_close_cleanly
    python3 -B "$qa/client_session.py" --check-proof "$here/../.client-session-quiet" || refuse client_session_unverified
    python3 -B "$here/verify-shared.py" "$game" "$run" || refuse saved_world_rejected
) 9>"$game/.craftai-shared-launch.lock"
