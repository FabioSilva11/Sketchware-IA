package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class Game3DSceneTransitionsTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void nestedTransitionKeepsDestinationOnRenameDuplicateAndSaveAndBlocksDelete() throws Exception {
        var scenes = new Game3DSceneCollection();
        int first = scenes.create("Fase 1");
        int target = scenes.create("Fase 2");
        assertTrue("a real destination is accepted", scenes.replaceScene(first, withTarget(scenes.readScene(first), target)));
        assertTrue(scenes.rename(target, "Chegada"));
        int copy = scenes.duplicate(first, "Cópia");
        assertTrue(copy > target);
        assertEquals(scenes.readScene(first), scenes.readScene(copy));
        assertFalse(scenes.deleteScene(target));

        var saved = temp.getRoot().toPath().resolve("switch-scenes.json");
        assertTrue(scenes.save(saved));
        var reloaded = new Game3DSceneCollection();
        assertTrue(reloaded.open(saved));
        assertEquals(scenes.snapshot(), reloaded.snapshot());
        assertTrue(reloaded.deleteScene(first));
        assertFalse(reloaded.deleteScene(target));
        assertTrue(reloaded.deleteScene(copy));
        assertEquals(target, reloaded.initialId());
    }

    @Test public void selfAndMissingTargetsAreRejectedWithoutChangingCollection() {
        var scenes = new Game3DSceneCollection();
        int first = scenes.create("Fase 1");
        int target = scenes.create("Fase 2");
        assertTrue("a real destination is accepted", scenes.replaceScene(first, withTarget(scenes.readScene(first), target)));
        var before = scenes.snapshot();
        assertFalse(scenes.replaceScene(first, withTarget(scenes.readScene(first), first)));
        assertFalse(scenes.replaceScene(first, withTarget(scenes.readScene(first), target + 1)));
        var corrupt = scenes.snapshot();
        corrupt.getAsJsonArray("scenes").remove(1);
        assertFalse(scenes.load(corrupt));
        assertEquals(before, scenes.snapshot());
    }

    @Test public void deletingDestinationPrunesOnlyHistoryThatCouldRestoreItsRemovedSwitch() {
        var document = new Game3DNativeDocument();
        var initial = document.snapshot();
        int target = 9;
        var program = withTarget(document.snapshot(), target).getAsJsonObject("program");
        assertTrue(document.setProgram(program));
        assertTrue(document.setProgram(null));
        int newObject = document.insert("cube", 1, 1, 1);
        assertTrue(newObject > 0);
        assertTrue(document.undo()); // Leave a valid redo entry as well.
        document.pruneHistoryForDeletedScene(target);

        assertTrue(document.undo());
        assertEquals(initial.get("objects"), document.snapshot().get("objects"));
        assertTrue(document.getProgram().isEmpty());
        assertFalse(document.undo()); // Never restores the stale destination.
        assertTrue(document.redo());
        assertTrue(document.redo()); // Ordinary geometry edit still survives.
        assertEquals("cube", document.getObject(newObject).get("shape").getAsString());
    }

    @Test public void runtimeProjectionKeepsTheInitialSceneAndEveryOtherScene() {
        var scenes = new Game3DSceneCollection();
        int first = scenes.create("Fase 1");
        int target = scenes.create("Fase 2");
        assertTrue(scenes.replaceScene(first, withTarget(scenes.readScene(first), target)));
        var project = GameSourceProject3d.fromCollection(scenes.snapshot());
        var runtime = new Game3DSceneCollection();
        assertTrue(runtime.load(project.runtimeCollection()));
        assertEquals(first, runtime.initialId());
        assertEquals(scenes.readScene(first), runtime.readScene(first));
        assertEquals(scenes.readScene(target), runtime.readScene(target));
    }

    private static JsonObject withTarget(JsonObject document, int id) {
        document.add("program", JsonParser.parseString("""
            {"button_press":[{"op":"if","args":[{"op":"boolean","args":[true]}],"body":[{"op":"switch_scene","args":[%d]}]}]}
            """.formatted(id)));
        return document;
    }
}
