package pro.sketchware.activities.game3d;

import static org.junit.Assert.*;

import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class Game3DModelArchiveAssetsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void singleArchivesOnlyReferencedBytesAndUsesNoProviderFileNames() throws Exception {
        var root = temporary.newFolder().toPath();
        var cache = temporary.newFolder().toPath();
        var store = new Game3DModelAssets(root);
        byte[] chosen = Game3DModelImportJobTest.golden("png");
        var png = put(store, chosen, "../../arquivo privado");
        var unused = put(store, Game3DModelImportJobTest.golden("jpeg"), "unused.jpg");
        var scene = new Game3DNativeDocument();
        assertNotEquals(0, scene.insertModel(png.id(), "../does-not-become-a-zip-path", 5, 0, 2));
        var prepared = Game3DModelArchiveAssets.prepareSingle(root, scene.snapshot(), cache);
        try (prepared) {
            assertEquals(1, prepared.count());
            assertEquals(chosen.length, prepared.totalBytes());
            // Saved contents cannot change after preflight even if a source is corrupted before ZIP writing.
            Files.write(png.path(), new byte[]{9, 9, 9});
            Map<String, byte[]> entries = unzip(prepared);
            assertEquals(List.of("game3d-models/" + png.id() + ".glb"), List.copyOf(entries.keySet()));
            assertArrayEquals(chosen, entries.values().iterator().next());
            assertFalse(entries.containsKey("game3d-models/" + unused.id() + ".glb"));
        }
        assertEmpty(cache);
        assertThrows(IOException.class, () -> unzip(prepared));
    }

    @Test public void collectionDeduplicatesAcrossScenesAndEmitsStableOrder() throws Exception {
        var root = temporary.newFolder().toPath();
        var cache = temporary.newFolder().toPath();
        var store = new Game3DModelAssets(root);
        var first = put(store, Game3DModelImportJobTest.golden("png"), "first");
        var second = put(store, Game3DModelImportJobTest.golden("jpeg"), "second");
        var one = new Game3DNativeDocument();
        int a = one.insertModel(first.id(), "one");
        assertNotEquals(0, one.duplicate(a));
        var two = new Game3DNativeDocument();
        var flags = new JsonObject();
        flags.addProperty("visible", false);
        flags.addProperty("active", false);
        assertTrue(two.updateObject(two.insertModel(second.id(), "hidden"), flags));
        assertNotEquals(0, two.insertModel(first.id(), "shared"));
        var collection = new Game3DSceneCollection();
        assertTrue(collection.fromSingle("Cena inicial", one));
        int another = collection.create("Cena adicional");
        assertTrue(collection.replaceScene(another, two.snapshot()));
        try (var prepared = Game3DModelArchiveAssets.prepareCollection(root, collection, cache)) {
            assertEquals(2, prepared.count());
            assertEquals((long) first.size() + second.size(), prepared.totalBytes());
            var entries = unzip(prepared);
            assertEquals(entries.keySet().stream().sorted().toList(), List.copyOf(entries.keySet()));
            assertArrayEquals(store.read(first.id()), entries.get("game3d-models/" + first.id() + ".glb"));
            assertArrayEquals(store.read(second.id()), entries.get("game3d-models/" + second.id() + ".glb"));
        }
        assertEmpty(cache);
    }

    @Test public void missingOrCorruptAssetFailsPreflightAndCleansPartialStage() throws Exception {
        var root = temporary.newFolder().toPath();
        var cache = temporary.newFolder().toPath();
        var store = new Game3DModelAssets(root);
        var low = put(store, Game3DModelImportJobTest.golden(null), "low");
        byte[] png = Game3DModelImportJobTest.golden("png");
        var high = put(store, png, "high");
        assertTrue(low.id().compareTo(high.id()) < 0);
        var scene = new Game3DNativeDocument();
        assertNotEquals(0, scene.insertModel(low.id(), "one"));
        assertNotEquals(0, scene.insertModel(high.id(), "two"));
        Files.delete(high.path());
        IOException missing = assertThrows(IOException.class,
                () -> Game3DModelArchiveAssets.prepareSingle(root, scene.snapshot(), cache));
        assertTrue(missing.getMessage().contains(high.id()));
        assertEmpty(cache);
        put(store, png, "restored");
        Files.write(high.path(), Game3DModelImportJobTest.golden("jpeg"));
        assertThrows(IOException.class, () -> Game3DModelArchiveAssets.prepareSingle(root, scene.snapshot(), cache));
        assertEmpty(cache);
    }

    @Test public void aggregateCapsAndNonCanonicalInputsFailWithoutLeavingFiles() throws Exception {
        var root = temporary.newFolder().toPath();
        var cache = temporary.newFolder().toPath();
        var store = new Game3DModelAssets(root);
        var first = put(store, Game3DModelImportJobTest.golden(null), "first");
        var second = put(store, Game3DModelImportJobTest.golden("png"), "second");
        var scene = new Game3DNativeDocument();
        scene.insertModel(first.id(), "one");
        scene.insertModel(second.id(), "two");
        long oneByteShort = (long) first.size() + second.size() - 1;
        assertThrows(IOException.class,
                () -> Game3DModelArchiveAssets.prepare(root, List.of(scene.snapshot()), cache, 1, oneByteShort + 1));
        assertEmpty(cache);
        assertThrows(IOException.class,
                () -> Game3DModelArchiveAssets.prepare(root, List.of(scene.snapshot()), cache, 2, oneByteShort));
        assertEmpty(cache);
        JsonObject invalid = scene.snapshot();
        invalid.getAsJsonArray("objects").get(0).getAsJsonObject().addProperty("asset_id", first.id());
        assertThrows(GodotProjectArchive.InvalidSceneException.class,
                () -> Game3DModelArchiveAssets.prepareSingle(root, invalid, cache));
        assertEmpty(cache);
    }

    @Test public void oldScenesDoNotNeedAnAssetFolderOrTemporaryStage() throws Exception {
        var scene = new Game3DNativeDocument();
        try (var prepared = Game3DModelArchiveAssets.prepareSingle(null, scene.snapshot(), null)) {
            assertEquals(0, prepared.count());
            assertEquals(0, prepared.totalBytes());
            assertTrue(unzip(prepared).isEmpty());
        }
    }

    private static Game3DModelAssets.Asset put(Game3DModelAssets store, byte[] bytes, String name) throws IOException {
        return store.importGlb(new ByteArrayInputStream(bytes), name);
    }

    private static Map<String, byte[]> unzip(Game3DModelArchiveAssets.Prepared prepared) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) { prepared.writeTo(zip); }
        Map<String, byte[]> members = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(buffer.toByteArray()))) {
            for (var item = zip.getNextEntry(); item != null; item = zip.getNextEntry()) {
                assertNull(members.put(item.getName(), zip.readAllBytes()));
            }
        }
        return members;
    }

    private static void assertEmpty(Path directory) throws IOException {
        try (var contents = Files.list(directory)) { assertEquals(0, contents.count()); }
    }
}
