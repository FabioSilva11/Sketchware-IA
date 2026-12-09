package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class Game3DNativeTerrainTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void terrainIsPlacedManuallyWithFlatGrassAndExpectedTransform() {
        var doc = new Game3DNativeDocument();
        assertEquals(0, doc.countShape("terrain"));
        int terrain = doc.insert("terrain", 2, 3, -4);
        assertTrue("manual placement creates a terrain", terrain > 0);
        var object = doc.getObject(terrain);
        assertEquals("Terreno", object.get("name").getAsString());
        assertEquals(JsonParser.parseString("[2,3,-4]"), object.get("position"));
        assertEquals(JsonParser.parseString("[16,1,16]"), object.get("scale"));
        assertEquals(JsonParser.parseString("""
                {"surface":"grass","heights":[0,0,0,0,0,0,0,0,0]}
                """), object.get("terrain"));
        assertTrue(doc.transform(terrain, new double[]{1,2,3}, new double[]{0,15,0}, new double[]{20,1,18}));
        assertEquals(JsonParser.parseString("[20,1,18]"), doc.getObject(terrain).get("scale"));
    }

    @Test public void surfaceAndSamplesAreOneUndoableEditAndPersistInTheirOriginalOrder() throws Exception {
        var doc = new Game3DNativeDocument();
        int terrain = doc.insert("terrain", 0, 0, 0);
        assertTrue("manual placement creates a terrain", terrain > 0);
        var flat = doc.getObject(terrain);
        var heights = new double[]{-4, 0.25, 1, 2, -3, 3.5, 6, 7, 8};
        assertTrue(doc.setTerrain(terrain, "stone", heights));
        heights[0] = 7;
        var edited = doc.getObject(terrain);
        assertEquals(JsonParser.parseString("""
                {"surface":"stone","heights":[-4,0.25,1,2,-3,3.5,6,7,8]}
                """), edited.get("terrain"));
        assertTrue(doc.undo());
        assertEquals(flat, doc.getObject(terrain));
        assertTrue(doc.redo());
        assertEquals(edited, doc.getObject(terrain));

        var file = temp.getRoot().toPath().resolve("terrain.json");
        assertTrue(doc.save(file));
        var reopened = new Game3DNativeDocument();
        assertTrue(reopened.open(file));
        assertEquals(edited, reopened.getObject(terrain));
    }

    @Test public void invalidAndLockedEditsLeaveTerrainUnchanged() {
        var doc = new Game3DNativeDocument();
        int terrain = doc.insert("terrain", 0, 0, 0);
        assertTrue("manual placement creates a terrain", terrain > 0);
        var before = doc.snapshot();
        var heights = new double[9];
        assertFalse(doc.setTerrain(terrain, "sand", heights));
        assertFalse(doc.setTerrain(terrain, null, heights));
        assertFalse(doc.setTerrain(terrain, "grass", new double[8]));
        assertFalse(doc.setTerrain(terrain, "grass", null));
        heights[1] = Double.NaN;
        assertFalse(doc.setTerrain(terrain, "earth", heights));
        heights[1] = Double.POSITIVE_INFINITY;
        assertFalse(doc.setTerrain(terrain, "earth", heights));
        heights[1] = 8.01;
        assertFalse(doc.setTerrain(terrain, "earth", heights));
        heights[1] = -4.01;
        assertFalse(doc.setTerrain(terrain, "earth", heights));
        heights[1] = 2;
        assertFalse(doc.setTerrain(1, "earth", heights));
        assertFalse(doc.updateObject(terrain, JsonParser.parseString("{\"shape\":\"plane\"}").getAsJsonObject()));
        assertEquals(before, doc.snapshot());
        assertTrue(doc.undo()); // Invalid edits did not add to history.
        assertNull(doc.getObject(terrain));
        assertTrue(doc.redo());
        assertTrue(doc.updateObject(terrain, JsonParser.parseString("{\"locked\":true}").getAsJsonObject()));
        var locked = doc.snapshot();
        assertFalse(doc.setTerrain(terrain, "earth", heights));
        assertEquals(locked, doc.snapshot());
    }
}
