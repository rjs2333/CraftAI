#!/usr/bin/env bash
# Optional exact upstream scalar rehearsal; this neither creates a world nor boots Minecraft.
set -euo pipefail
umask 077
if [[ "$#" -ne 3 ]]; then
  printf 'usage: bash qa/ars-source-storage/native-getters.sh LOCKED_268_INPUTS ORIGINAL_ARS_5.14.0_JAR ARS_SOURCE_PRODUCT_268_JAR\n' >&2
  exit 2
fi
deps=$(realpath -e -- "$1")
ars=$(realpath -e -- "$2")
script=$(cd "$(dirname -- "$0")" && pwd -P)
root=$(cd "$script/../.." && pwd -P)
jar=$(realpath -e -- "$3")
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
[[ -f "$jar" && ! -L "$jar" ]] || exit 2
printf '%s  %s\n' 7042a3522e7c2fd716b6c0c4e5e63f98150618766fbbd6a29a8b18e793bdab4f "$jar" |
 sha256sum -c --status
printf '%s  %s\n' 24cb2ec429f830428fb7d133c6240605431d3ea6dfa0a0e5dc513a0f52b22092 "$ars" |
 sha256sum -c --status
printf '%s  %s\n' 427caf7b803f0829a8e726f9902e1463da0e07296a5b11e28405dabe7a87419a "$root/dependencies.sha256" |
 sha256sum -c --status
(cd "$deps"; sha256sum -c --status "$root/dependencies.sha256")
unzip -p "$deps/game/mods/mineai-0.1.4-neoforge-1.21.1.jar" 'META-INF/jarjar/com.dwinovo.numen.api.numen_api-neoforge-1.21.1-0.1.4.jar' > "$tmp/numen_api.jar"
printf '%s  %s\n' bab412612b6535ec817ab8c032cf085485933e8621c1052840ecc6e72df0535e "$tmp/numen_api.jar" |
 sha256sum -c --status
cp="$deps/mc/libraries/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-client.jar:$jar:$ars:$tmp/numen_api.jar"
while IFS= read -r line; do cp="$cp:$deps/$(printf '%s' "$line"|cut -d ' ' -f3-)"; done < "$root/dependencies.sha256"
java -Xmx256m -m jdk.compiler/com.sun.tools.javac.Main -proc:none -encoding UTF-8 -source 21 -target 21 \
  -cp "$cp" -d "$tmp/classes" "$script/NativeStorageProof.java"
java -Xmx256m -cp "$tmp/classes:$cp" longlong.worksite.NativeStorageProof "$script/single-world.lua"
