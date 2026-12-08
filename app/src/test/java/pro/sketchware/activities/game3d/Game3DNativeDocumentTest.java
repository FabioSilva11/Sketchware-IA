package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class Game3DNativeDocumentTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void editsTransformsAndHistoryWithoutReusingIds() {
        var doc = new Game3DNativeDocument();
        assertEquals(3, doc.objects().size());
        assertFalse(doc.canUndo());
        int id = doc.insert("capsule", 7, 1.5, -2);
        assertEquals(4, id);
        assertTrue(doc.rename(id, "Cápsula do jogador"));
        assertTrue(doc.transform(id, new double[]{1, 2, 3}, new double[]{40, 50, 60}, new double[]{0.01, 5, 6}));
        assertEquals(50, axis(doc, id, "rotation", 1), 0);
        assertTrue(doc.setScale(id, 2, 0, -5, true));
        assertEquals(2, axis(doc, id, "scale", 2), 0);
        assertTrue(doc.undo());
        assertEquals(6, axis(doc, id, "scale", 2), 0);
        assertTrue(doc.redo());
        assertEquals(2, axis(doc, id, "scale", 2), 0);
        int copy = doc.duplicate(id);
        assertEquals(5, copy);
        assertTrue(doc.undo());
        assertNull(doc.getObject(copy));
        assertEquals(6, doc.insert("torus", 0, 0, 0));
        assertFalse(doc.canRedo());
        assertEquals("Cápsula do jogador", doc.getObject(id).get("name").getAsString());
    }

    @Test
    public void keepsDataOnInvalidEditsLoadAndReadBack() {
        var doc = new Game3DNativeDocument();
        var snapshot = doc.snapshot();
        assertEquals(0, doc.insert("not-a-shape", 0, 0, 0));
        assertEquals(0, doc.insert("plane", Double.NaN, 0, 0));
        assertFalse(doc.rename(1, "\n"));
        assertFalse(doc.setScale(1, 0, 1, 1, true));
        assertFalse(doc.updateObject(1, json("{\"id\":5}")));
        assertFalse(doc.updateObject(1, json("{\"parent_id\":9}")));
        assertFalse(doc.load(json("{\"version\":4}")));
        assertEquals(snapshot, doc.snapshot());
        assertFalse(doc.canUndo());
        var object = doc.getObject(1);
        object.addProperty("name", "externo");
        assertEquals("Cubo", doc.getObject(1).get("name").getAsString());
    }

    @Test
    public void subtreeLockCycleDuplicateDeleteAndUndo() {
        var doc = new Game3DNativeDocument();
        var parent = json("{\"parent_id\":1}");
        assertTrue(doc.updateObject(2, parent));
        parent.addProperty("parent_id", 19);
        assertEquals(1, doc.getObject(2).get("parent_id").getAsInt());
        assertFalse(doc.updateObject(1, json("{\"parent_id\":2}")));
        assertTrue(doc.updateObject(2, json("{\"locked\":true}")));
        assertFalse(doc.delete(1));
        assertFalse(doc.rename(2, "Bloqueado"));
        assertTrue(doc.updateObject(2, json("{\"locked\":false}")));
        int cloned = doc.duplicate(1);
        assertEquals(4, cloned);
        assertEquals(4, doc.getObject(5).get("parent_id").getAsInt());
        assertTrue(doc.delete(1));
        assertNull(doc.getObject(2));
        assertTrue(doc.undo());
        assertEquals(1, doc.getObject(2).get("parent_id").getAsInt());
    }

    @Test
    public void atomicSaveReopenAndFailedDestination() throws Exception {
        Path root = temp.getRoot().toPath();
        Path path = root.resolve("scene3d.json");
        var doc = new Game3DNativeDocument();
        assertTrue(doc.save(path));
        var entry = GodotSceneGraphValidator.parse(Files.readAllBytes(path));
        assertEquals(doc.snapshot(), entry);
        assertTrue(doc.rename(1, "Coração"));
        assertTrue(doc.save(path));
        byte[] saved = Files.readAllBytes(path);
        var reopened = new Game3DNativeDocument();
        assertTrue(reopened.open(path));
        assertEquals(doc.snapshot(), reopened.snapshot());
        assertFalse(reopened.canUndo());
        assertFalse(doc.save(root.resolve("no-parent/não.json")));
        assertArrayEquals(saved, Files.readAllBytes(path));
        Path bad = root.resolve("bad.json");
        Files.writeString(bad, "{\"version\":4}");
        assertFalse(reopened.open(bad));
        assertEquals(doc.snapshot(), reopened.snapshot());
    }

    @Test
    public void legacyImportKeepsGoalShapeScriptsAndSource() throws Exception {
        Path path = temp.getRoot().toPath().resolve("old.json");
        String legacy = """
            {"version":3,"cubes":[[2,0,1]],"goal":[0,0,-2],"shapes":{"2,0,1":"sphere"},
              "scripts":{"goal":[{"op":"message","arg":"Chegou!"}]}}
            """;
        Files.writeString(path, legacy);
        var doc = new Game3DNativeDocument();
        assertFalse(doc.open(path));
        assertTrue(doc.openLegacy(path));
        assertEquals("sphere", doc.getObject(1).get("shape").getAsString());
        assertEquals(-2, doc.snapshot().getAsJsonArray("goal").get(2).getAsInt());
        assertEquals("Chegou!", doc.snapshot().getAsJsonObject("scripts").getAsJsonArray("goal")
                .get(0).getAsJsonObject().get("arg").getAsString());
        assertEquals(legacy, Files.readString(path));
        var current = doc.snapshot();
        assertFalse(doc.importLegacy(json("{\"version\":2,\"cubes\":[[1,0,1]],\"goal\":[1,0,1]}")));
        assertFalse(doc.importLegacy(json("{\"version\":3,\"cubes\":[[1,0,1]],\"shapes\":{\"0,0,0\":\"sphere\"}}")));
        assertFalse(doc.importLegacy(json("{\"version\":1,\"cubes\":[[1,1,1]]}")));
        Files.writeString(path, "{\"version\":1,\"version\":1,\"cubes\":[]}");
        assertFalse(doc.openLegacy(path));
        assertEquals(current, doc.snapshot());
    }

    @Test
    public void programEditsAreDetachedUndoableAndSavedWithTheScene() throws Exception {
        var doc = new Game3DNativeDocument();
        var program = json("""
            {"update":[{"op":"set_var","args":["z",{"op":"get_z","args":[1]}]}]}
            """);
        assertFalse(doc.snapshot().has("program"));
        assertEquals(new JsonObject(), doc.getProgram());
        assertTrue(doc.setProgram(program));
        assertEquals(program, doc.getProgram());
        assertFalse(doc.delete(1));
        assertFalse(doc.setProgram(json("""
            {"update":[{"op":"set_var","args":["z",{"op":"get_z","args":[9]}]}]}
            """)));
        doc.getProgram().remove("update");
        program.remove("update");
        assertTrue(doc.getProgram().has("update"));
        assertTrue(doc.undo());
        assertFalse(doc.snapshot().has("program"));
        assertTrue(doc.redo());
        assertTrue(doc.getProgram().has("update"));

        Path scene = temp.getRoot().toPath().resolve("program.json");
        assertTrue(doc.save(scene));
        var reopened = new Game3DNativeDocument();
        assertTrue(reopened.open(scene));
        assertEquals(doc.getProgram(), reopened.getProgram());
        assertTrue(reopened.setProgram(null));
        assertFalse(reopened.snapshot().has("program"));
        assertTrue(reopened.delete(1));
        assertTrue(reopened.undo());
        assertTrue(reopened.undo());
        assertNotNull(reopened.getObject(1));
        assertTrue(reopened.getProgram().has("update"));
    }

    @Test
    public void historyIsBounded() {
        var doc = new Game3DNativeDocument();
        for (int i = 0; i < 37; i++) assertTrue(doc.rename(1, "Nome " + i));
        for (int i = 0; i < Game3DNativeDocument.HISTORY_LIMIT; i++) assertTrue(doc.undo());
        assertFalse(doc.undo());
        assertEquals("Nome 4", doc.getObject(1).get("name").getAsString());
    }

    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }

    private static double axis(Game3DNativeDocument doc, int id, String field, int axis) {
        return doc.getObject(id).getAsJsonArray(field).get(axis).getAsDouble();
    }
}
