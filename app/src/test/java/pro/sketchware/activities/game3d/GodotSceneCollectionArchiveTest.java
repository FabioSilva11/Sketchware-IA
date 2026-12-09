package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

public class GodotSceneCollectionArchiveTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void archivesBothScenesAndTheirDefinedInitialId() throws Exception {
        Path path = temp.getRoot().toPath().resolve("collection.json");
        Path archive = temp.getRoot().toPath().resolve("play.zip");
        var collection = fixture();
        assertTrue(collection.save(path));
        byte[] original = Files.readAllBytes(path);
        var savedSnapshot = collection.snapshot();
        assertTrue(collection.makeInitial(1)); // Do not export newer, uncommitted editor state.
        assertThrows(IOException.class, () -> GodotSceneCollectionArchive.write(
                path, path, GodotSceneCollectionArchiveTest::present));
        assertArrayEquals(original, Files.readAllBytes(path));
        GodotSceneCollectionArchive.write(archive, path, GodotSceneCollectionArchiveTest::present);
        assertArrayEquals(original, Files.readAllBytes(path));
        try (var zip = new ZipFile(archive.toFile())) {
            Set<String> entries = new HashSet<>();
            zip.stream().forEach(entry -> entries.add(entry.getName()));
            assertEquals(Set.of("project.godot", "scene-collection-v1.json",
                    "game3d/collection_play.tscn", "game3d/collection_play.gd", "game3d/game_scene_runner.gd",
                    "game3d/glb_static_model_loader.gd", "game3d/glb_character_loader.gd", "game3d/scene_hud_overlay.gd",
                    "game3d/scene_collection.gd", "game3d/scene_graph.gd", "game3d/scene_model.gd",
                    "game3d/scene_playtest.gd", "game3d/scene_block_program.gd", "game3d/editor_scene_renderer.gd",
                    "game3d/terrain_mesh.gd",
                    "game3d/demo_3d.tscn", "game3d/demo_3d.gd", "Godot-LICENSE.txt", "Godot-COPYRIGHT.txt"), entries);
            try (var input = zip.getInputStream(zip.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY))) {
                var bundled = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                assertEquals(savedSnapshot, bundled);
                assertEquals(2, bundled.get("initial_id").getAsInt());
                assertEquals(1, bundled.getAsJsonArray("scenes").get(0).getAsJsonObject().get("id").getAsInt());
            }
        }
    }

    @Test
    public void missingRuntimeAssetKeepsExistingZipUntouched() throws Exception {
        Path root = temp.getRoot().toPath();
        Path archive = root.resolve("play.zip");
        byte[] before = "last valid archive".getBytes(StandardCharsets.UTF_8);
        Files.write(archive, before);
        assertThrows(IOException.class, () -> GodotSceneCollectionArchive.write(archive, fixture(), name -> {
            if (name.endsWith("game_scene_runner.gd")) throw new IOException("Runner missing");
            return present(name);
        }));
        assertArrayEquals(before, Files.readAllBytes(archive));
        try (var files = Files.list(root)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    public void rejectsUnsupportedModelAndOtherMalformedProjectsBeforeOpeningAssets() throws Exception {
        Path root = temp.getRoot().toPath();
        Path source = root.resolve("collection.json");
        Path archive = root.resolve("play.zip");
        var unsupported = fixture().snapshot();
        var object = unsupported.getAsJsonArray("scenes").get(0).getAsJsonObject()
                .getAsJsonObject("document").getAsJsonArray("objects").get(0).getAsJsonObject();
        object.addProperty("shape", "model");
        object.addProperty("asset_id", "a".repeat(64));
        Files.writeString(source, unsupported.toString());
        assertThrows(GodotSceneCollectionArchive.UnsupportedModelException.class,
                () -> GodotSceneCollectionArchive.write(archive, source, name -> {
            throw new AssertionError("Must validate the project before reading assets");
        }));
        assertFalse(Files.exists(archive));
        assertTrue(fixture().load(unsupported)); // Valid in the editor; not yet portable.
    }

    private static ByteArrayInputStream present(String name) {
        return new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8));
    }

    private static Game3DSceneCollection fixture() {
        var collection = new Game3DSceneCollection();
        var first = new Game3DNativeDocument();
        assertTrue(first.rename(1, "Primeira"));
        assertTrue(collection.fromSingle("Cena sem marca inicial", first));
        assertEquals(2, collection.create("Cena inicial"));
        var second = new Game3DNativeDocument();
        assertTrue(second.load(collection.readScene(2)));
        assertEquals(1, second.insert("sphere", 0, 0, 0));
        assertTrue(second.setProgram(JsonParser.parseString("""
            {"start":[{"op":"set_xyz","args":[1,{"op":"number","args":[5]},
            {"op":"number","args":[0]},{"op":"number","args":[0]}]}]}
            """).getAsJsonObject()));
        assertTrue(collection.replaceScene(2, second.snapshot()));
        assertTrue(collection.makeInitial(2));
        return collection;
    }

    /** Standalone smoke preparation; validates and writes a real archive from the Android asset tree. */
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        Path assets = Path.of(args[1]);
        Path godotProject = args.length >= 3 ? Path.of(args[2]) : null;
        GodotSceneCollectionArchive.write(output, fixture(), name -> {
            if (args.length >= 3 && name.startsWith("game3d/") && !name.startsWith("game3d/export/")) {
                Path source = godotProject.resolve(Path.of(name).getFileName());
                if (Files.isRegularFile(source) && (name.endsWith(".gd") || name.endsWith(".tscn"))) {
                    // Apply the Android mirror's resource-root rewrite into the test ZIP only.
                    return present(Files.readString(source)
                            .replaceAll("res://([A-Za-z0-9_]+\\.(gd|tscn))", "res://game3d/$1"));
                }
            }
            return Files.newInputStream(assets.resolve(name));
        });
    }
}
