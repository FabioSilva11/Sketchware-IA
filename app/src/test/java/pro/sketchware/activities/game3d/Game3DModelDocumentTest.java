package pro.sketchware.activities.game3d;

import static org.junit.Assert.*;

import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class Game3DModelDocumentTest {
    @Rule public final TemporaryFolder project = new TemporaryFolder();

    private static final String FIRST = "12".repeat(32);
    private static final String SECOND = "ae".repeat(32);

    @Test public void insertsMovesDuplicatesAndReopensModelWithoutCopyingAsset() throws Exception {
        var scene = new Game3DNativeDocument();
        int id = scene.insertModel(FIRST, "Paralelepípedo", 8, 1.5, -2);
        assertEquals(4, id);
        var created = scene.getObject(id);
        assertEquals("model", created.get("shape").getAsString());
        assertEquals(FIRST, created.get("asset_id").getAsString());
        assertEquals("Paralelepípedo", created.get("name").getAsString());
        assertEquals(1.5, created.getAsJsonArray("position").get(1).getAsDouble(), 0);
        assertTrue(scene.undo());
        assertNull(scene.getObject(id));
        assertTrue(scene.redo());
        assertEquals(created, scene.getObject(id));
        assertTrue(scene.rename(id, "Modelo do cenário"));
        assertTrue(scene.transform(id, new double[]{2, 0, 0}, new double[]{0, 90, 0}, new double[]{2, 2, 2}));
        int duplicate = scene.duplicate(id);
        assertEquals(5, duplicate);
        assertEquals(FIRST, scene.getObject(duplicate).get("asset_id").getAsString());
        assertTrue(scene.delete(id));
        assertNull(scene.getObject(id));
        assertEquals(FIRST, scene.getObject(duplicate).get("asset_id").getAsString());
        var file = project.getRoot().toPath().resolve("scenegraph-v4.json");
        assertTrue(scene.save(file));
        assertEquals(scene.snapshot(), GodotSceneGraphValidator.parse(Files.readAllBytes(file)));
        var reopened = new Game3DNativeDocument();
        assertTrue(reopened.open(file));
        assertEquals(scene.snapshot(), reopened.snapshot());
        assertFalse(reopened.canUndo());
    }

    @Test public void protectsIdentifierAndDistinguishesExplicitOrOriginPlacement() {
        var scene = new Game3DNativeDocument();
        var before = scene.snapshot();
        assertEquals(0, scene.insert("model", 0, 0, 0));
        assertEquals(0, scene.insertModel("../" + FIRST, "Modelo"));
        assertEquals(0, scene.insertModel(SECOND.toUpperCase(java.util.Locale.ROOT), "Modelo"));
        assertEquals(0, scene.insertModel(FIRST, "Modelo", 1001, 0, 0));
        assertEquals(before, scene.snapshot());
        assertFalse(scene.canUndo());
        int id = scene.insertModel(FIRST, null);
        assertEquals("Modelo 3D", scene.getObject(id).get("name").getAsString());
        for (var axis : scene.getObject(id).getAsJsonArray("position")) assertEquals(0, axis.getAsDouble(), 0);
        var existing = scene.snapshot();
        JsonObject patch = new JsonObject();
        patch.addProperty("asset_id", SECOND);
        assertFalse(scene.updateObject(id, patch));
        patch.remove("asset_id");
        patch.addProperty("shape", "sphere");
        assertFalse(scene.updateObject(id, patch));
        patch.addProperty("shape", "model");
        assertFalse(scene.updateObject(1, patch));
        assertEquals(existing, scene.snapshot());
    }

    @Test public void rejectsAssetMetadataOnNonModelsWithoutInvalidatingExistingV4() throws Exception {
        var scene = new Game3DNativeDocument();
        JsonObject old = scene.snapshot();
        byte[] v4 = old.toString().getBytes(StandardCharsets.UTF_8);
        assertEquals(old, GodotSceneGraphValidator.parse(v4));
        JsonObject mixed = old.deepCopy();
        JsonObject primitive = mixed.getAsJsonArray("objects").get(0).getAsJsonObject();
        primitive.addProperty("asset_id", FIRST);
        assertFalse(scene.load(mixed));
        primitive.remove("asset_id");
        primitive.addProperty("shape", "model");
        assertFalse(scene.load(mixed));
        primitive.addProperty("asset_id", "a".repeat(63));
        assertFalse(scene.load(mixed));
        primitive.addProperty("asset_id", FIRST + ".glb");
        assertFalse(scene.load(mixed));
        primitive.addProperty("asset_id", FIRST);
        assertTrue(scene.load(mixed));
        assertEquals(FIRST, scene.getObject(1).get("asset_id").getAsString());
    }
}
