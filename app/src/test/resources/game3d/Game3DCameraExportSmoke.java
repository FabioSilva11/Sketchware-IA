package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** JVM side of the real Java -> Godot project ZIP camera regression. */
public final class Game3DCameraExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]), fixture = Path.of(args[2]);
        Path vault = Files.createDirectory(output.resolve("camera-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "open legacy v4 without camera");
        check(doc.insert("character", 0, 0, 0) == 1, "author character");
        int floorId = doc.insert("plane", 0, -0.025, 0);
        check(floorId == 2 && doc.transform(floorId, new double[]{0, -0.025, 0},
                new double[]{0, 0, 0}, new double[]{16, 1, 16}), "author floor for camera motion");
        var project = new Game3DSceneCollection();
        check(project.fromSingle("Sem câmera", doc), "legacy v4 scene kept in collection");

        int cameraId = doc.insert("camera", 6, 3, -4);
        check(cameraId == 3, "insert native camera");
        check(doc.getObject(cameraId).get("active").getAsBoolean()
                && doc.getObject(cameraId).get("visible").getAsBoolean()
                && doc.cameraPreviewId() == 0,
                "placed camera is available without automatically becoming the startup camera");
        check(doc.transform(cameraId, new double[]{6, 3, -4}, new double[]{-23, 37, 8},
                new double[]{1, 1, 1}), "precise authored camera position and rotation");
        check(!doc.transform(cameraId, new double[]{6, 3, -4}, new double[]{-23, 37, 8},
                new double[]{1, 1.1, 1}), "camera cannot scale");
        addVariant(project, 1, 2, "Câmera inativa", doc);

        check(doc.setCameraPreview(cameraId, true), "explicit startup selection");
        Game3DModelAssets.Asset model;
        try (var in = Files.newInputStream(fixture)) {
            model = new Game3DModelAssets(vault).importGlb(in, "Presença da câmera.glb");
        }
        check(doc.insertModel(model.id(), model.displayName(), 40, 0, 40) == 4,
                "exercise pre-staged GLB renderer route");
        Path saved = output.resolve("authored-camera-scene.json");
        check(doc.save(saved), "save active scene");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(saved) && reopened.snapshot().equals(doc.snapshot()), "reopen exact camera transform and state");
        addVariant(project, 2, 3, "Câmera ativa e modelo", reopened);
        check(reopened.updateObject(cameraId, object("{\"visible\":false}")), "hide active camera");
        addVariant(project, 3, 4, "Câmera oculta", reopened);

        int secondId = reopened.insert("camera", 1, 3, 1);
        check(secondId == 5 && reopened.cameraPreviewId() == cameraId
                && !reopened.getObject(secondId).get("camera_preview").getAsBoolean(),
                "second camera receives its own ID without changing initial camera");
        check(reopened.setCameraPreview(secondId, true), "change startup camera");
        addVariant(project, 4, 5, "Duas câmeras", reopened);

        Path collection = output.resolve("authoring-collection.json");
        project.save(collection);
        var reopenedCollection = new Game3DSceneCollection();
        check(reopenedCollection.open(collection) && reopenedCollection.snapshot().equals(project.snapshot()),
                "reopen all distinct camera states");
        Path zip = output.resolve("camera.zip");
        GodotSceneCollectionArchive.write(zip, reopenedCollection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(project.snapshot()), "ZIP preserves all states and exact authored pose");
        }
        System.out.println("PASS: native camera creation, precise transform, save/reopen, and real ZIP including GLB.");
    }

    private static void addVariant(Game3DSceneCollection project, int source, int id,
                                   String name, Game3DNativeDocument doc) {
        check(project.duplicate(source, name) == id && project.replaceScene(id, doc.snapshot()), "save variant " + name);
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
}
