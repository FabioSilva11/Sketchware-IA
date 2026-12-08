package pro.sketchware.activities.game3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import org.junit.Test;

public class Game3DNativeMoveEditTest {
    @Test public void moveWritesOnlyLocalPositionAndCreatesOneUndoStep() {
        Game3DNativeDocument doc = new Game3DNativeDocument();
        assertTrue(doc.transform(1, new double[]{1, 2, 3}, new double[]{10, 20, 30}, new double[]{2, 3, 4}));
        JsonObject before = doc.getObject(1);
        assertTrue(Game3DNativeMoveEdit.apply(doc, 1, "[1.25,2,3]"));
        assertEquals(1.25, doc.getObject(1).getAsJsonArray("position").get(0).getAsDouble(), 0);
        assertEquals(before.get("rotation"), doc.getObject(1).get("rotation"));
        assertEquals(before.get("scale"), doc.getObject(1).get("scale"));
        assertFalse(Game3DNativeMoveEdit.apply(doc, 1, "[1.25,2.0,3.0]"));
        assertTrue(doc.undo());
        assertEquals(before, doc.getObject(1));
        assertTrue(doc.redo());
        assertEquals(1.25, doc.getObject(1).getAsJsonArray("position").get(0).getAsDouble(), 0);
    }

    @Test public void invalidCoordinatesAndMissingObjectsDontTouchHistory() {
        Game3DNativeDocument doc = new Game3DNativeDocument();
        assertFalse(Game3DNativeMoveEdit.apply(doc, 9, "[1,2,3]"));
        for (String invalid : new String[]{"[0,0]", "[0,0,\"0\"]", "[1e309,0,0]", "[1000.001,0,0]", "[1,0,]", "[1,0,0] false"}) {
            assertFalse(invalid, Game3DNativeMoveEdit.apply(doc, 1, invalid));
        }
        assertFalse(doc.canUndo());
    }

    @Test public void lockedOrHiddenAncestorsRejectMove() {
        Game3DNativeDocument doc = new Game3DNativeDocument();
        int group = doc.insert("group", 0, 0, 0);
        JsonObject parent = new JsonObject();
        parent.addProperty("parent_id", group);
        assertTrue(doc.updateObject(1, parent));
        for (String field : new String[]{"locked", "visible", "active"}) {
            boolean blocked = field.equals("locked");
            JsonObject property = new JsonObject();
            property.addProperty(field, blocked);
            assertTrue(doc.updateObject(group, property));
            JsonObject snapshot = doc.snapshot();
            assertFalse(Game3DNativeMoveEdit.apply(doc, 1, "[1,0,0]"));
            assertEquals(snapshot, doc.snapshot());
            property.addProperty(field, !blocked);
            assertTrue(doc.updateObject(group, property));
        }
        assertTrue(Game3DNativeMoveEdit.apply(doc, 1, "[1,0,0]"));
    }
}
