#!/usr/bin/env bash
# From the repository root: GSON_JAR=/path/to/gson.jar bash app/src/test/resources/game3d/run_character_visual_archive_smoke.sh
set -euo pipefail
: "${GSON_JAR:?Set GSON_JAR to a Gson 2.14+ JAR}"
java_cmd=${JAVA_HOME:+$JAVA_HOME/bin/}java
javac_cmd=${JAVA_HOME:+$JAVA_HOME/bin/}javac
src=app/src/main/java/pro/sketchware/activities/game3d
tests=app/src/test/resources/game3d
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
"$javac_cmd" -cp "$GSON_JAR" -d "$work" \
    "$src"/{Game3DNativeDocument,Game3DFloatingBlocksCodec,GodotSceneGraphValidator,GodotSceneCollectionArchive,GodotProjectArchive,Game3DBlockAstCodec,Game3DBlockCatalog,Game3DSceneCollection,Game3DModelArchiveAssets,Game3DModelAssets,Game3DHudImageAssets,Game3DHudImageArchive,Game3DCharacterAssets,Game3DCharacterProfile,Game3DCharacterArchiveAssets}.java \
    "$tests/Game3DCharacterVisualArchiveSmoke.java"
"$java_cmd" -cp "$work:$GSON_JAR" pro.sketchware.activities.game3d.Game3DCharacterVisualArchiveSmoke \
    "$work" "$PWD/app/src/main/assets" "$PWD/$tests/character-fixtures/boneco_articulado.glb"
if [[ $# -eq 1 ]]; then
    cp "$work/animated-character.zip" "$1"
fi
