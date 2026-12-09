package pro.sketchware.activities.game3d;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds an explicitly multi-scene bundle without altering the existing single-scene exporter. */
final class GodotSceneCollectionArchive {
    static final String COLLECTION_ENTRY = "scene-collection-v1.json";
    private static final int MAX_ASSET_BYTES = 4 * 1024 * 1024;
    private static final String[][] BUNDLED_FILES = {
            {"project.godot", "game3d/export/collection_project.godot"},
            {"game3d/collection_play.tscn", "game3d/export/collection_play.tscn"},
            {"game3d/collection_play.gd", "game3d/export/collection_play.gd"},
            {"game3d/game_scene_runner.gd", "game3d/game_scene_runner.gd"},
            {"game3d/glb_static_model_loader.gd", "game3d/glb_static_model_loader.gd"},
            {"game3d/glb_character_loader.gd", "game3d/glb_character_loader.gd"},
            {"game3d/scene_collection.gd", "game3d/scene_collection.gd"},
            {"game3d/scene_graph.gd", "game3d/scene_graph.gd"},
            {"game3d/terrain_mesh.gd", "game3d/terrain_mesh.gd"},
            {"game3d/scene_model.gd", "game3d/scene_model.gd"},
            {"game3d/scene_playtest.gd", "game3d/scene_playtest.gd"},
            {"game3d/scene_hud_overlay.gd", "game3d/scene_hud_overlay.gd"},
            {"game3d/scene_block_program.gd", "game3d/scene_block_program.gd"},
            {"game3d/editor_scene_renderer.gd", "game3d/editor_scene_renderer.gd"},
            {"game3d/demo_3d.tscn", "game3d/demo_3d.tscn"},
            {"game3d/demo_3d.gd", "game3d/demo_3d.gd"},
            {"Godot-LICENSE.txt", "game3d/Godot-LICENSE.txt"},
            {"Godot-COPYRIGHT.txt", "game3d/Godot-COPYRIGHT.txt"}
    };

    private GodotSceneCollectionArchive() {}

    static final class UnsupportedModelException extends IOException {
        UnsupportedModelException() { super("GLB models are not supported by the multi-scene archive"); }
    }

    static void write(Path output, Path savedCollection, GodotProjectArchive.AssetSource assets) throws IOException {
        if (savedCollection == null || !Files.isRegularFile(savedCollection, LinkOption.NOFOLLOW_LINKS)) {
            throw new GodotProjectArchive.MissingSceneException();
        }
        if (output != null && output.toAbsolutePath().normalize().equals(savedCollection.toAbsolutePath().normalize())) {
            throw new IOException("ZIP destination must not replace the saved collection");
        }
        var collection = new Game3DSceneCollection();
        if (!collection.open(savedCollection)) throw new GodotProjectArchive.InvalidSceneException();
        write(output, collection, assets);
    }

    static void write(Path output, Game3DSceneCollection collection, GodotProjectArchive.AssetSource assets)
            throws IOException {
        write(output, collection, assets, null, null);
    }

    static void write(Path output, Game3DSceneCollection collection, GodotProjectArchive.AssetSource assets,
                      Path projectDirectory, Path privateStage) throws IOException {
        write(output, collection, assets, projectDirectory, privateStage, null);
    }

    static void write(Path output, Game3DSceneCollection collection, GodotProjectArchive.AssetSource assets,
                      Path projectDirectory, Path privateStage, Game3DHudImageAssets images) throws IOException {
        if (collection == null) throw new GodotProjectArchive.MissingSceneException();
        var snapshot = collection.snapshot();
        // Pathless callers retain the old guarantee. The editor supplies a verified vault.
        if (projectDirectory == null) {
            for (JsonElement entry : snapshot.getAsJsonArray("scenes")) {
                requirePortable(entry.getAsJsonObject().getAsJsonObject("document"));
            }
        }
        var validated = new Game3DSceneCollection();
        if (!validated.load(snapshot)) throw new GodotProjectArchive.InvalidSceneException();
        for (var entry : validated.listScenes()) {
            if (Game3DBlockAstCodec.hasAuthoringBlock(validated.readScene(entry.id()))) {
                throw new GodotProjectArchive.InvalidSceneException();
            }
        }
        ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(snapshot.toString()));
        if (bytes.remaining() > Game3DSceneCollection.FILE_LIMIT) throw new GodotProjectArchive.InvalidSceneException();
        byte[] document = new byte[bytes.remaining()];
        bytes.get(document);
        if (output == null || assets == null) throw new IOException("Missing ZIP destination or Godot assets");
        Path destination = output.toAbsolutePath();
        if (Files.isSymbolicLink(destination)) throw new IOException("ZIP destination must not be a link");
        try (var prepared = projectDirectory == null ? null
                : Game3DModelArchiveAssets.prepareCollection(projectDirectory, validated, privateStage)) {
            writeArchive(destination, document, assets, prepared, Game3DHudImageArchive.prepare(validated, images),
                    Game3DCharacterArchiveAssets.prepare(validated, projectDirectory));
        }
    }

    private static void writeArchive(Path destination, byte[] document, GodotProjectArchive.AssetSource assets,
                                     Game3DModelArchiveAssets.Prepared prepared,
                                     java.util.List<Game3DHudImageAssets.Verified> images,
                                     java.util.List<Game3DCharacterAssets.Verified> characters) throws IOException {
        Path temporary = Files.createTempFile(destination.getParent(), "scene-collection-", ".tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                writeEntry(zip, COLLECTION_ENTRY, new ByteArrayInputStream(document), Game3DSceneCollection.FILE_LIMIT);
                if (prepared != null) prepared.writeTo(zip);
                Game3DHudImageArchive.writeTo(zip, images);
                Game3DCharacterArchiveAssets.writeTo(zip, characters);
                for (String[] mapping : BUNDLED_FILES) {
                    try (InputStream input = assets.open(mapping[1])) {
                        if (input == null) throw new IOException("Missing bundled Godot asset: " + mapping[1]);
                        writeEntry(zip, mapping[0], input, MAX_ASSET_BYTES);
                    }
                }
            }
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    // Model references are not portable until the verified GLB vault is bundled.
    static void requirePortable(JsonObject document) throws UnsupportedModelException, GodotProjectArchive.InvalidSceneException {
        for (JsonElement value : document.getAsJsonArray("objects")) {
            var object = value.getAsJsonObject();
            if (object.has("character_visual") || object.has("surface_texture")
                    || "hud_image".equals(object.get("shape").getAsString())) {
                throw new GodotProjectArchive.InvalidSceneException();
            }
            if ("model".equals(object.get("shape").getAsString()) || object.has("asset_id")) {
                throw new UnsupportedModelException();
            }
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, InputStream input, int limit) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        byte[] buffer = new byte[8192];
        int total = 0;
        for (int count; (count = input.read(buffer)) != -1; ) {
            if ((total += count) > limit) throw new IOException("Oversize Godot asset: " + name);
            zip.write(buffer, 0, count);
        }
        if (total == 0) throw new IOException("Empty Godot asset: " + name);
        zip.closeEntry();
    }
}
