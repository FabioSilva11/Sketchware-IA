#!/usr/bin/env bash
# Run from the repository root with GSON_JAR pointing to a Gson 2.14+ JAR.
set -euo pipefail
: "${GSON_JAR:?Set GSON_JAR to the path of a Gson 2.14+ JAR}"
java_cmd=${JAVA_HOME:+$JAVA_HOME/bin/}java
javac_cmd=${JAVA_HOME:+$JAVA_HOME/bin/}javac
godot_cmd=${GODOT_BIN:-godot}
ffmpeg_cmd=${FFMPEG_BIN:-ffmpeg}
src=app/src/main/java/pro/sketchware/activities/game3d
tests=app/src/test/resources/game3d
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export XDG_CACHE_HOME="$work/cache" XDG_DATA_HOME="$work/data"

"$javac_cmd" -cp "$GSON_JAR" -d "$work" \
    "$src"/{Game3DNativeDocument,Game3DFloatingBlocksCodec,GodotSceneGraphValidator,GodotSceneCollectionArchive,GodotProjectArchive,Game3DBlockAstCodec,Game3DBlockCatalog,Game3DSceneCollection,Game3DModelArchiveAssets,Game3DModelAssets,Game3DCharacterAssets,Game3DCharacterProfile,Game3DCharacterArchiveAssets,Game3DHudImageAssets,Game3DHudImageArchive}.java \
    "$tests"/{Game3DHudImageAssetsSmoke,Game3DHudImageExportSmoke}.java
cp="$work:$GSON_JAR"
"$java_cmd" -Djava.awt.headless=true -cp "$cp" pro.sketchware.activities.game3d.Game3DHudImageAssetsSmoke "$ffmpeg_cmd"
"$java_cmd" -Djava.awt.headless=true -cp "$cp" pro.sketchware.activities.game3d.Game3DHudImageExportSmoke "$work" "$PWD/app/src/main/assets"

mkdir "$work/zip" "$work/runtime"
unzip -oq "$work/hud-image.zip" -d "$work/zip"
cp "$tests/hud_image_export_smoke.gd" "$work/zip/"
"$godot_cmd" --headless --path "$work/zip" -s res://hud_image_export_smoke.gd
printf '[application]\nconfig/name="HudImageSmoke"\n[rendering]\nrenderer/rendering_method="gl_compatibility"\n' > "$work/runtime/project.godot"
ln -s "$PWD/app/src/main/assets/game3d" "$work/runtime/game3d"
cp "$tests/hud_image_runtime_smoke.gd" "$work/runtime/"
"$godot_cmd" --headless --path "$work/runtime" -s res://hud_image_runtime_smoke.gd
