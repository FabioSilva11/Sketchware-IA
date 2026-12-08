package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

public class Game3DSceneCollectionFlowTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void migratesSingleDocumentAndPersistsDistinctEditedScenesWithInitial() throws Exception {
        Path root = temp.getRoot().toPath();
        Path priorV4 = root.resolve("scenegraph-v4.json");
        Path savedProject = root.resolve("scene-collection-v1.json");
        var document = new Game3DNativeDocument();
        assertTrue(document.rename(1, "Objeto do primeiro mapa"));
        assertTrue(document.save(priorV4));
        byte[] original = Files.readAllBytes(priorV4);

        var scenes = new Game3DSceneCollection();
        assertTrue(document.open(priorV4));
        assertTrue(scenes.fromSingle("Primeira", document));
        assertTrue(document.rename(2, "Edição não salva"));
        // Switching copies the active draft into the in-memory collection, not onto disk.
        assertTrue(scenes.replaceScene(1, document.snapshot()));
        int next = scenes.create("Segunda");
        assertEquals(2, next);
        assertTrue(document.load(scenes.readScene(next)));
        assertEquals(1, document.insert("sphere", 1, 2, 3));
        assertTrue(document.rename(1, "Objeto da segunda"));
        assertTrue(scenes.makeInitial(next));
        assertFalse(Files.exists(savedProject));
        assertTrue(scenes.replaceScene(next, document.snapshot()));
        assertTrue(scenes.save(savedProject));

        var reopening = new Game3DSceneCollection();
        assertTrue(reopening.open(savedProject));
        assertEquals(2, reopening.initialId());
        assertTrue(document.load(reopening.readScene(reopening.initialId())));
        assertEquals("Objeto da segunda", document.getObject(1).get("name").getAsString());
        assertTrue(document.load(reopening.readScene(1)));
        assertEquals("Objeto do primeiro mapa", document.getObject(1).get("name").getAsString());
        assertEquals("Edição não salva", document.getObject(2).get("name").getAsString());
        assertArrayEquals(original, Files.readAllBytes(priorV4));
    }

    @Test
    public void exportsExplicitSelectedSavedSceneWithoutChangingTheCollection() throws Exception {
        Path root = temp.getRoot().toPath();
        Path saved = root.resolve("scene-collection-v1.json");
        Path staged = root.resolve("single-export.json");
        Path archive = root.resolve("selected-scene.zip");
        var scenes = new Game3DSceneCollection();
        var first = new Game3DNativeDocument();
        assertTrue(first.rename(1, "Primeira"));
        assertTrue(scenes.fromSingle("Inicial", first));
        assertEquals(2, scenes.create("Exportar essa"));
        var second = new Game3DNativeDocument();
        assertTrue(second.load(scenes.readScene(2)));
        assertEquals(1, second.insert("sphere", 8, 3, 7));
        assertTrue(second.setProgram(JsonParser.parseString("""
            {"start":[{"op":"set_var","args":["altura",{"op":"get_y","args":[1]}]}]}
            """).getAsJsonObject()));
        assertTrue(scenes.replaceScene(2, second.snapshot()));
        assertTrue(scenes.save(saved));
        byte[] wholeProject = Files.readAllBytes(saved);

        var persisted = new Game3DSceneCollection();
        assertTrue(persisted.open(saved));
        var exportDoc = new Game3DNativeDocument();
        assertTrue(exportDoc.load(persisted.readScene(2)));
        assertTrue(exportDoc.save(staged));
        GodotProjectArchive.write(archive, staged, name -> new ByteArrayInputStream(name.getBytes(StandardCharsets.UTF_8)));
        try (ZipFile zip = new ZipFile(archive.toFile());
             var in = zip.getInputStream(zip.getEntry("scene3d.json"))) {
            var exported = GodotSceneGraphValidator.parse(in.readAllBytes());
            assertEquals(second.snapshot(), exported);
            assertFalse(exported.has("scenes"));
        }
        assertArrayEquals(wholeProject, Files.readAllBytes(saved));
    }
}
