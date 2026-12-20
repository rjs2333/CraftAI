#!/usr/bin/env bash
set -euo pipefail
umask 077
qa=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
stage=$(mktemp -d "${RUNNER_TEMP:-/tmp}/wire-save-gate.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
mkdir "$stage/classes" "$stage/game-cases"
java -Xmx128m -m jdk.compiler/com.sun.tools.javac.Main -source 21 -target 21 -d "$stage/classes" \
  "$qa/src/craftai/powahwire/FreshSaveGate.java" "$qa/test/craftai/powahwire/FreshSaveGateTest.java"
java -Xmx128m -ea -cp "$stage/classes" craftai.powahwire.FreshSaveGateTest "$stage/game-cases"
