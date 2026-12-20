#!/usr/bin/env bash
# This explicit, keyless HMC CI mode is only for the single approved thin test profile.
set -euo pipefail
: "${JAVA_HOME_21_X64:?}" "${JAVA_HOME_25_X64:?}" "${LAYOUT_HMC_JAR:?}" "${LAYOUT_CLIENT_PROFILE:?}" "${HMC_FILES_LOCATION:?}"
: "${CRAFTAI_SHARED_JVM_FLAGS:?}" "${CRAFTAI_SHARED_GAME:?}"
test "${GITHUB_ACTIONS:-}" = true && test "${GITHUB_REPOSITORY:-}" = rjs2333/CraftAI
test "${GITHUB_REF:-}" = refs/heads/qa/layout-preview-one-world-live
test "${GITHUB_EVENT_NAME:-}" = push && test "${GITHUB_RUN_ATTEMPT:-}" = 1
test "${CRAFTAI_LAYOUT_ONE_SHOT:-}" = layout-preview-readonly-explicit-v1
test -f "$LAYOUT_CLIENT_PROFILE" && test -f "$LAYOUT_HMC_JAR"
test -d "$CRAFTAI_SHARED_GAME" && test ! -L "$CRAFTAI_SHARED_GAME"
# Everything else (connector, runner and user credentials) stays outside this process.
exec env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="$JAVA_HOME_21_X64" HMC_FILES_LOCATION="$HMC_FILES_LOCATION" \
  LANG=C.UTF-8 LIBGL_ALWAYS_SOFTWARE=1 GITHUB_ACTIONS=true CI=true \
  xvfb-run -a -s "-screen 0 960x600x24 +extension GLX +render -noreset" \
  "$JAVA_HOME_25_X64/bin/java" -Dhmc.xvfb.check=true -jar "$LAYOUT_HMC_JAR" launch --offline \
  --target version-file --jvm "-Djava.awt.headless=true -Xmx3G $CRAFTAI_SHARED_JVM_FLAGS" "$LAYOUT_CLIENT_PROFILE"
