#!/usr/bin/env bash
set -euo pipefail
: "${JAVA_HOME_21_X64:?}" "${JAVA_HOME_25_X64:?}" "${WAVE_HMC_JAR:?}" "${WAVE_PROFILE:?}" "${HMC_FILES_LOCATION:?}"
: "${CRAFTAI_SHARED_JVM_FLAGS:?}" "${CRAFTAI_SHARED_GAME:?}"
test "${GITHUB_ACTIONS:-}" = true && test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_REF:-}" = refs/heads/qa/wave1-magic-shared-live
test -f "$WAVE_PROFILE" && test -f "$WAVE_HMC_JAR"
# HeadlessMC upstream permits this mode solely in headless CI. This opens no
# server/LAN session, does not log in or alter authentication, and has no tokens.
# HMC/FML/compiler are separate processes; the last command starts one client.
# Only these process-local test settings are passed into it.
exec env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="$JAVA_HOME_21_X64" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
    LIBGL_ALWAYS_SOFTWARE=1 LANG=C.UTF-8 GITHUB_ACTIONS=true CI=true \
    xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" \
    "$JAVA_HOME_25_X64/bin/java" -Dhmc.xvfb.check=true -jar "$WAVE_HMC_JAR" launch --offline \
    --target version-file --jvm "-Djava.awt.headless=true -Xmx3G $CRAFTAI_SHARED_JVM_FLAGS" "$WAVE_PROFILE"
