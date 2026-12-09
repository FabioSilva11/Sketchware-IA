package pro.sketchware.activities.game3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class GodotProjectArchiveTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void emitsOnlyPortableProjectFilesWithTheSavedScene() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scene3d.json");
        Path destination = directory.resolve("project.zip");
        String model = "{\"version\":1,\"cubes\":[[1,0,2]]}";
        Files.writeString(scene, model);
        Files.writeString(directory.resolve("other-project.txt"), "must not be included");

        GodotProjectArchive.write(destination, scene, GodotProjectArchiveTest::asset);

        try (ZipFile zip = new ZipFile(destination.toFile())) {
            assertEquals(Set.of("project.godot", "game3d/play.tscn", "game3d/editor.gd",
                            "game3d/scene_model.gd", "game3d/editor_shell.gd",
                            "game3d/editor_logic.gd", "scene3d.json", "Godot-LICENSE.txt",
                            "Godot-COPYRIGHT.txt"),
                    zip.stream().map(ZipEntry::getName).collect(Collectors.toSet()));
            assertEquals(model, read(zip, "scene3d.json"));
            assertEquals("game3d/export/project.godot", read(zip, "project.godot"));
            assertEquals("game3d/export/play.tscn", read(zip, "game3d/play.tscn"));
            assertEquals("game3d/Godot-COPYRIGHT.txt", read(zip, "Godot-COPYRIGHT.txt"));
        }
    }

    @Test
    public void graphExportUsesOnlyStandaloneGraphRuntimeAssets() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scenegraph-v4.json");
        Path destination = directory.resolve("graph.zip");
        String model = """
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{}}
                """;
        Files.writeString(scene, model);

        GodotProjectArchive.write(destination, scene, GodotProjectArchiveTest::asset);

        try (ZipFile zip = new ZipFile(destination.toFile())) {
            assertEquals(model, read(zip, "scene3d.json"));
            assertEquals("game3d/export/graph_project.godot", read(zip, "project.godot"));
            assertEquals("game3d/scene_playtest.gd", read(zip, "game3d/scene_playtest.gd"));
            assertEquals(18, zip.size());
            assertEquals("game3d/terrain_mesh.gd", read(zip, "game3d/terrain_mesh.gd"));
            assertEquals("game3d/glb_character_loader.gd", read(zip, "game3d/glb_character_loader.gd"));
            assertEquals("game3d/scene_hud_overlay.gd", read(zip, "game3d/scene_hud_overlay.gd"));
            assertEquals("game3d/glb_static_model_loader.gd", read(zip, "game3d/glb_static_model_loader.gd"));
            assertEquals("game3d/scene_block_program.gd", read(zip, "game3d/scene_block_program.gd"));
            assertEquals(null, zip.getEntry("game3d/workbench.gd"));
            assertEquals(null, zip.getEntry("game3d/editor_logic.gd"));
        }
    }

    @Test
    public void graphExportRefusesUnbundledModelBeforeOpeningAssetsOrDestination() throws Exception {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scenegraph-v4.json");
        Path destination = directory.resolve("graph.zip");
        var document = new Game3DNativeDocument();
        var model = document.snapshot();
        var node = model.getAsJsonArray("objects").get(0).getAsJsonObject();
        node.addProperty("shape", "model");
        node.addProperty("asset_id", "a".repeat(64));
        assertEquals(true, document.load(model));
        assertEquals(true, document.save(scene));
        assertThrows(GodotSceneCollectionArchive.UnsupportedModelException.class, () ->
                GodotProjectArchive.write(destination, scene, name -> {
                    throw new AssertionError("Assets must not be opened for a refused model graph");
                }));
        assertFalse(Files.exists(destination));
    }

    @Test
    public void missingSceneDoesNotCreateArchive() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path destination = directory.resolve("project.zip");
        assertThrows(GodotProjectArchive.MissingSceneException.class, () ->
                GodotProjectArchive.write(destination, directory.resolve("scene3d.json"),
                        GodotProjectArchiveTest::asset));
        assertFalse(Files.exists(destination));
    }

    @Test
    public void sceneOverLimitIsRejectedBeforeReadingAssets() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scene3d.json");
        Files.write(scene, new byte[(int) GodotProjectArchive.MAX_SCENE_BYTES + 1]);
        assertThrows(IOException.class, () ->
                GodotProjectArchive.write(directory.resolve("project.zip"), scene,
                        name -> { throw new AssertionError("Unexpected asset: " + name); }));
    }

    @Test
    public void unreadableAssetFailsExport() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scene3d.json");
        Files.writeString(scene, "{\"version\":1,\"cubes\":[]}");
        assertThrows(IOException.class, () ->
                GodotProjectArchive.write(directory.resolve("project.zip"), scene, name -> {
                    throw new IOException("Missing asset: " + name);
                }));
    }

    @Test
    public void exportsVersionTwoWithDistinctGoal() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scene3d.json");
        Path destination = directory.resolve("project.zip");
        String model = "{\"version\":2.0,\"cubes\":[[8,0,-8]],\"goal\":[5,0,-5]}";
        Files.writeString(scene, model);
        GodotProjectArchive.write(destination, scene, GodotProjectArchiveTest::asset);
        try (ZipFile zip = new ZipFile(destination.toFile())) {
            assertEquals(model, read(zip, "scene3d.json"));
        }
    }

    @Test
    public void rejectsCorruptUnsupportedAndOverlappingSceneBeforeCreatingZip() throws IOException {
        Path directory = temp.getRoot().toPath();
        Path scene = directory.resolve("scene3d.json");
        Path destination = directory.resolve("project.zip");
        for (String model : new String[] {
                "",
                "{\"version\":1,\"cubes\":[}",
                "{\"version\":1,\"cubes\":[]} trailing",
                "{\"version\":4,\"cubes\":[]}",
                "{\"version\":2,\"cubes\":[[1,0,2]],\"goal\":[1,0,2]}",
                "{\"version\":2,\"cubes\":[],\"goal\":[6,0,0]}",
                "{\"version\":2,\"cubes\":[]}",
                "{\"version\":1,\"cubes\":[[1,0,0],[1.0,0,-0.0]]}",
                "{\"version\":1,\"cubes\":[[1,1,0]]}",
                "{\"version\":1,\"cubes\":[[1.01,0,0]]}",
                "{\"version\":1,\"cubes\":[[1e309,0,0]]}",
                "{\"version\":1,\"cubes\":[[\"1\",0,0]]}"
        }) {
            Files.writeString(scene, model);
            assertThrows(model, GodotProjectArchive.InvalidSceneException.class, () ->
                    GodotProjectArchive.write(destination, scene,
                            name -> { throw new AssertionError("Unexpected asset: " + name); }));
            assertFalse(Files.exists(destination));
        }
    }

    @Test
    public void exportsVersionThreeWithoutChangingSceneBytes() throws IOException {
        Path scene = temp.getRoot().toPath().resolve("scene3d.json");
        Path destination = temp.getRoot().toPath().resolve("project.zip");
        String model = """
                {"version":3,"cubes":[[-2,0,1],[2,0,1]],"goal":[0,0,2],
                 "shapes":{"-2,0,1":"platform"},"scripts":{
                    "start":[{"op":"move","arg":"east"},{"op":"win"}],
                    "goal":[{"op":"message","arg":"%s"}]}}
                """.formatted("🙂".repeat(80));
        Files.writeString(scene, model);
        GodotProjectArchive.write(destination, scene, GodotProjectArchiveTest::asset);
        try (ZipFile zip = new ZipFile(destination.toFile())) {
            assertEquals(model, read(zip, "scene3d.json"));
            assertEquals("game3d/editor_shell.gd", read(zip, "game3d/editor_shell.gd"));
            assertEquals("game3d/editor_logic.gd", read(zip, "game3d/editor_logic.gd"));
        }
    }

    @Test
    public void rejectsInvalidVersionThreeMetadataBeforeExport() throws IOException {
        Path scene = temp.getRoot().toPath().resolve("scene3d.json");
        Path destination = temp.getRoot().toPath().resolve("project.zip");
        for (String metadata : new String[] {
                "\"shapes\":{\"1,0,1\":\"sphere\"}",
                "\"shapes\":{\"-2,0,1\":\"cube\"}",
                "\"shapes\":{\"-2,0,1\":{\"shape\":\"sphere\"}}",
                "\"scripts\":{\"goal\":[{\"op\":\"win\"}]}",
                "\"scripts\":{\"goal\":[{\"op\":\"move\",\"arg\":\"left\"}]}",
                "\"scripts\":{\"start\":[{\"op\":\"win\",\"arg\":null}]}",
                "\"scripts\":{\"other\":[]}",
                "\"scripts\":{\"start\":[{\"op\":\"message\",\"arg\":\"" + "a".repeat(81) + "\"}]}",
                "\"scripts\":{\"start\":[" + "{\"op\":\"win\"},".repeat(12) + "{\"op\":\"win\"}]}",
                "\"scripts\":{\"start\":[1]}",
                "\"scripts\":{\"start\":[]},\"unexpected\":[]",
                "\"goal\":[-2,0,1]"
        }) {
            String model = "{\"version\":3,\"cubes\":[[-2,0,1]]," + metadata + "}";
            Files.writeString(scene, model);
            assertThrows(model, GodotProjectArchive.InvalidSceneException.class, () ->
                    GodotProjectArchive.write(destination, scene, GodotProjectArchiveTest::asset));
            assertFalse(Files.exists(destination));
        }
    }

    private static InputStream asset(String name) {
        return new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(ZipFile zip, String name) throws IOException {
        try (InputStream input = zip.getInputStream(zip.getEntry(name))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
