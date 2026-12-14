#!/bin/bash
# Dev-only: checks every built line's runtime jar for mixin hooks whose target doesn't exist in that line's Minecraft (a method,
# an @At member, an accessor). Flint's mixin configs have "defaultRequire": 0, so such a hook is skipped without a word at run
# time (round 12: the watermark's screen hook on 1.21.11/1.21.10, missing from a rename list). Build the lines first; run from
# game-runtime: bash tools/mixin_audit/audit.sh. Prints one MISS line per problem; exits 1 when there is any.
cd "$(dirname "$0")/../.." || exit 3
LM="$HOME/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft"
ASM=$(ls "$HOME"/.gradle/caches/modules-2/files-2.1/org.ow2.asm/asm/9.1*/*/asm-9.1*.jar 2>/dev/null | sort -V | tail -1)
JAVA=${JAVA:-java}
[ -n "$ASM" ] || { echo "ASM 9.10+ not in the Gradle cache"; exit 3; }
status=0
audit() { # LINE MODJAR MCJAR
  [ -f "$2" ] && [ -f "$3" ] || { echo "$1: not built (or no Minecraft jar in Loom's cache), skipped"; return; }
  out=$("$JAVA" -cp "$ASM" tools/mixin_audit/MixinAudit.java "$2" "$3" 2>&1)
  echo "$out" | grep -E "^MISS" | sed "s/^/$1 /"
  echo "$1: $(echo "$out" | grep SUMMARY)"
  echo "$out" | grep -q "^MISS" && status=1
}
v=$(grep -o '"version": *"[^"]*"' ../app/package.json | head -1 | sed 's/.*"\([^"]*\)"$/\1/')
audit 26.4 build/libs/flint-game-runtime-$v.jar $LM/minecraft-merged-deobf/26.4/minecraft-merged-deobf-26.4.jar
audit 26.3 build/mc-26.3/libs/flint-game-runtime-$v+26.3.jar $LM/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar
audit 26.2 build/mc-26.2/libs/flint-game-runtime-$v+26.2.jar $LM/minecraft-merged-deobf/26.2/minecraft-merged-deobf-26.2.jar
audit 26.1 build/mc-26.1/libs/flint-game-runtime-$v+26.1.jar $LM/minecraft-merged-deobf/26.1.2/minecraft-merged-deobf-26.1.2.jar
for mc in 1.21.11 1.21.10 1.21.1 1.19.2 1.19; do
  audit $mc build/mc-$mc/libs/flint-game-runtime-$v+$mc.jar "$(ls $LM/minecraft-merged-intermediary/$mc-loom.*/minecraft-merged-intermediary-$mc-*.jar 2>/dev/null | head -1)"
done
audit 1.8.9 build/mc-1.8.9/libs/flint-game-runtime-$v+1.8.9.jar "$(ls $LM/minecraft-merged-calamus-gen2-intermediary-v2-intermediary/1.8.9-*/*.jar 2>/dev/null | head -1)"
exit $status
