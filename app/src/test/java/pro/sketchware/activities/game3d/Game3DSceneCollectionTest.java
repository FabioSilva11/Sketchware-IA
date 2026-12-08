package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class Game3DSceneCollectionTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void createsRenamesDuplicatesAndKeepsStableIds() {
        var scenes = new Game3DSceneCollection();
        assertEquals(0, scenes.initialId());
        assertEquals(1, scenes.create(" Entrada "));
        assertEquals(1, scenes.initialId());
        assertTrue(scenes.readScene(1).getAsJsonArray("objects").isEmpty());
        assertEquals(0, scenes.create("entrada"));
        assertEquals(2, scenes.duplicate(1, "Bônus"));
        assertFalse(scenes.rename(2, "ENTRADA"));
        assertTrue(scenes.rename(2, " BÔNUS "));
        assertTrue(scenes.makeInitial(2));
        assertFalse(scenes.makeInitial(99));
        assertEquals(2, scenes.initialId());
        assertTrue(scenes.deleteScene(2));
        assertEquals(1, scenes.initialId());
        assertFalse(scenes.deleteScene(1));
        assertEquals(3, scenes.create("Final"));
        assertEquals(List.of(new Game3DSceneCollection.SceneSummary(1, "Entrada"),
                new Game3DSceneCollection.SceneSummary(3, "Final")), scenes.listScenes());
        assertNull(scenes.readScene(2));
    }

    @Test
    public void migrationAndDuplicateKeepDetachedProgramAndObjects() {
        var nativeDoc = new Game3DNativeDocument();
        var program = json("""
            {"start":[{"op":"set_var","args":["x",{"op":"get_x","args":[1]}]}]}
            """);
        assertTrue(nativeDoc.setProgram(program));
        var scenes = new Game3DSceneCollection();
        assertTrue(scenes.fromSingle("Ação 🏝️", nativeDoc));
        assertEquals(nativeDoc.snapshot(), scenes.readScene(1));
        assertEquals(2, scenes.duplicate(1, "Novo"));
        var independent = scenes.readScene(2);
        independent.remove("program");
        assertTrue(scenes.replaceScene(2, independent));
        independent.addProperty("program", "outside");
        assertEquals(program, scenes.readScene(1).get("program"));
        assertFalse(scenes.readScene(2).has("program"));
        assertEquals(program, nativeDoc.getProgram());
        var invalid = nativeDoc.snapshot();
        invalid.getAsJsonArray("objects").remove(0);
        assertFalse(scenes.replaceScene(1, invalid));
        assertEquals(program, scenes.readScene(1).get("program"));
    }

    @Test
    public void limitsNamesSceneCountAndIdAllocation() {
        var scenes = new Game3DSceneCollection();
        assertEquals(0, scenes.create("A\u007fB"));
        assertEquals(0, scenes.create("A".repeat(65)));
        assertEquals(1, scenes.create("😺".repeat(64)));
        for (int i = 2; i <= 32; i++) assertEquals(i, scenes.create("Cena " + i));
        assertEquals(0, scenes.create("Acima do limite"));
        var max = scenes.snapshot();
        max.addProperty("next_id", 2147483647L);
        assertTrue(scenes.load(max));
        assertTrue(scenes.deleteScene(32));
        assertEquals(Integer.MAX_VALUE, scenes.create("Última alocação"));
        assertTrue(scenes.deleteScene(Integer.MAX_VALUE));
        assertEquals(0, scenes.create("Não reutiliza ID"));
    }

    @Test
    public void wholeCollectionLoadRejectsMalformedFieldsWithoutMutation() {
        var scenes = new Game3DSceneCollection();
        scenes.create("A");
        scenes.create("B");
        JsonObject before = scenes.snapshot();
        JsonObject bad = scenes.snapshot();
        bad.addProperty("initial_id", 9);
        assertFalse(scenes.load(bad));
        bad = scenes.snapshot();
        bad.getAsJsonArray("scenes").get(1).getAsJsonObject().addProperty("id", 1);
        assertFalse(scenes.load(bad));
        bad = scenes.snapshot();
        bad.getAsJsonArray("scenes").get(1).getAsJsonObject().addProperty("name", "a");
        assertFalse(scenes.load(bad));
        bad = scenes.snapshot();
        bad.getAsJsonArray("scenes").get(1).getAsJsonObject().addProperty("name", " B");
        assertFalse(scenes.load(bad));
        bad = scenes.snapshot();
        bad.getAsJsonArray("scenes").get(1).getAsJsonObject().getAsJsonObject("document").remove("goal");
        assertFalse(scenes.load(bad));
        assertEquals(before, scenes.snapshot());
    }

    @Test
    public void savesAtomicallyReopensAndDoesNotAdoptMalformedBytes() throws Exception {
        Path root = temp.getRoot().toPath();
        Path target = root.resolve("scenes.json");
        Path bad = root.resolve("bad.json");
        var scenes = new Game3DSceneCollection();
        assertFalse(scenes.save(target));
        assertTrue(scenes.fromSingle("Principal", new Game3DNativeDocument()));
        scenes.create("Secundária");
        assertTrue(scenes.save(target));
        assertTrue(scenes.makeInitial(2));
        assertTrue(scenes.save(target));
        byte[] saved = Files.readAllBytes(target);
        var reopened = new Game3DSceneCollection();
        assertTrue(reopened.open(target));
        assertEquals(scenes.snapshot(), reopened.snapshot());
        assertFalse(scenes.save(root.resolve("no directory/scenes.json")));
        assertArrayEquals(saved, Files.readAllBytes(target));
        Files.writeString(bad, scenes.snapshot().toString().replace("\"initial_id\":2", "\"initial_id\":2,\"initial_id\":1"));
        assertFalse(reopened.open(bad));
        Files.write(bad, new byte[]{(byte) 0xc3, (byte) 0x28});
        assertFalse(reopened.open(bad));
        Files.write(bad, new byte[Game3DSceneCollection.FILE_LIMIT + 1]);
        assertFalse(reopened.open(bad));
        assertEquals(scenes.snapshot(), reopened.snapshot());
    }

    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }
}
