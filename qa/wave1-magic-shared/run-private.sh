#!/usr/bin/env bash
# Invoked only when the operator deliberately starts this fixture on a reserved client slot.
set -euo pipefail
umask 077
test "$#" -ge 4
test "${CRAFTAI_SHARED_WITNESS:-}" = "ars-occultism-shared-explicit"
game=$1 run=$2
shift 2
test "$1" = --
shift
test "$#" -gt 0 && [[ "$run" =~ ^[a-f0-9]{16}$ ]]
[[ "$game" =~ ^/[A-Za-z0-9._/-]+$ ]] && test -d "$game" && test "$(realpath -- "$game")" = "$game"
test ! -L "$game/mods" && test -d "$game/mods"
test ! -e "$game/saves" && test ! -e "$game/servers.dat" && test ! -e "$game/craftai-wave-private.jsonl"
test -f "$game/mods/craftai-wave-shared-witness.jar" && test ! -L "$game/mods/craftai-wave-shared-witness.jar"
here=$(dirname -- "$(realpath -- "$0")")
(
  flock -n 9 || { printf 'FAIL shared_private_profile_already_locked\n' >&2; exit 1; }
  python3 -B "$here/check-staged-mods.py" "$game/mods"
  # A caller-provided adapter consumes these flags while invoking the already approved
  # official isolated .267 profile. This script neither picks an auth mode nor injects credentials.
  export CRAFTAI_SHARED_GAME="$game"
  export CRAFTAI_SHARED_RUN="$run"
  export CRAFTAI_SHARED_JVM_FLAGS="-Dcraftai.live.game=$game -Dcraftai.live.run=$run -Dcraftai.live.mode=ars_occultism_readonly -Dcraftai.live.wave.trace=true"
  if ! timeout 9m "$@" >"$game/shared-client-console.private.log" 2>&1; then
    printf 'FAIL shared_game_did_not_close_cleanly\n' >&2
    exit 1
  fi
  python3 -B "$here/verify-shared.py" "$game" "$run"
) 9>"$game/.craftai-shared-launch.lock"
