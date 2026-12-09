package pro.sketchware.activities.game3d;

import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class Game3DNativeCameraTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void addingSecondCameraDoesNotChangeTheStartupChoice() {
        var document = new Game3DNativeDocument();
        int first = document.insert("camera", 1, 0, 1);
        assertTrue(first > 0);
        assertTrue(document.setCameraPreview(first, true));
        int second = document.insert("camera", 2, 0, -3);
        assertTrue("Each Camera placement creates its own scene ID", second > first);
        assertTrue(startup(document, first));
        assertFalse(startup(document, second));
        assertTrue(document.getObject(second).get("active").getAsBoolean());
    }

    @Test
    public void startupSwitchIsOneUndoableEditAndSurvivesReopen() throws Exception {
        var document = new Game3DNativeDocument();
        int first = document.insert("camera", 1, 0, 1);
        int second = document.insert("camera", 2, 0, -3);
        assertTrue(document.setCameraPreview(first, true));
        assertTrue(document.setCameraPreview(second, true));
        assertFalse(startup(document, first));
        assertTrue(startup(document, second));
        assertTrue(document.undo());
        assertTrue(startup(document, first));
        assertFalse(startup(document, second));
        assertTrue(document.redo());

        Path sceneFile = temp.getRoot().toPath().resolve("scene.json");
        assertTrue(document.save(sceneFile));
        var reopened = new Game3DNativeDocument();
        assertTrue(reopened.open(sceneFile));
        assertFalse(startup(reopened, first));
        assertTrue(startup(reopened, second));
        assertTrue(reopened.setCameraPreview(second, false));
        assertFalse(startup(reopened, first));
        assertFalse(startup(reopened, second));
        assertTrue(reopened.getObject(second).get("active").getAsBoolean());
    }

    @Test
    public void legacyCameraStartupSurvivesUntilManuallyReplaced() {
        var document = new Game3DNativeDocument();
        int legacyId = document.insert("camera", 0, 0, 0);
        assertTrue(legacyId > 0);
        var legacy = document.snapshot();
        var camera = legacy.getAsJsonArray("objects").get(legacy.getAsJsonArray("objects").size() - 1).getAsJsonObject();
        camera.remove("camera_preview");
        camera.addProperty("active", true);
        assertTrue(document.load(legacy));

        int nextId = document.insert("camera", 2, 0, 3);
        assertTrue(nextId > legacyId);
        assertFalse(document.getObject(legacyId).has("camera_preview"));
        assertFalse(startup(document, nextId));
        assertTrue(document.setCameraPreview(nextId, true));
        assertFalse(startup(document, legacyId));
        assertTrue(document.getObject(legacyId).get("active").getAsBoolean());
        assertTrue(startup(document, nextId));

        assertTrue(document.undo());
        assertFalse(document.getObject(legacyId).has("camera_preview"));
        assertTrue(document.getObject(legacyId).get("active").getAsBoolean());
        assertFalse(startup(document, nextId));
    }

    @Test
    public void explicitStartupOverridesLegacyAndDeselectClearsAllCandidates() {
        var document = new Game3DNativeDocument();
        int first = document.insert("camera", 1, 0, 1);
        int second = document.insert("camera", 2, 0, -3);
        assertTrue(document.setCameraPreview(second, true));
        var imported = document.snapshot();
        var legacy = imported.getAsJsonArray("objects").get(3).getAsJsonObject();
        assertEquals(first, legacy.get("id").getAsInt());
        legacy.remove("camera_preview");
        assertTrue(document.load(imported));

        assertEquals(second, document.cameraPreviewId());
        assertTrue(document.setCameraPreview(second, false));
        assertEquals(0, document.cameraPreviewId());
        assertFalse(startup(document, first));
        assertFalse(startup(document, second));
        assertTrue(document.undo());
        assertEquals(second, document.cameraPreviewId());
    }

    private static boolean startup(Game3DNativeDocument document, int id) {
        return document.getObject(id).get("camera_preview").getAsBoolean();
    }
}
