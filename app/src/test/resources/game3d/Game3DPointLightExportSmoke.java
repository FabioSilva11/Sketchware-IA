package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/** Packs a real playable project from Java-authored scene records with light variants. */
public final class Game3DPointLightExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]), fixture = Path.of(args[2]);
        Path vault = Files.createDirectory(output.resolve("light-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "load older v4 without point-light fields");
        int camera = doc.insert("camera", 6, 3, -4);
        check(camera == 1 && doc.transform(camera, new double[]{6,3,-4}, new double[]{-23,37,8},
                new double[]{1,1,1}) && doc.updateObject(camera, object("{\"active\":true}")), "place separate active camera");
        int light = doc.insert("point_light", -2, 1.2, 5);
        check(light == 2, "insert native point light");
        var initialLight = doc.getObject(light);
        check(initialLight.get("active").getAsBoolean() && initialLight.get("visible").getAsBoolean(),
                "new light is active and visible");
        var position = initialLight.getAsJsonArray("position");
        check(position.get(0).getAsDouble() == -2 && Math.abs(position.get(1).getAsDouble() - 3) < 1e-8
                && position.get(2).getAsDouble() == 5, "native insertion preserves X/Z and raises Y by 1.8");
        check(initialLight.getAsJsonObject("point_light").equals(object("""
                {"color":"#FFFFFF","energy":1.4,"range":6.0}
                """)), "native illumination defaults");
        Game3DModelAssets.Asset model;
        try (var stream = Files.newInputStream(fixture)) {
            model = new Game3DModelAssets(vault).importGlb(stream, "Cubo de teste da luz.glb");
        }
        check(doc.insertModel(model.id(), model.displayName(), 40, 0, 40) == 3, "stage a portable GLB");
        check(doc.setPointLight(light, "#ff3322", 2.75, 9.5), "edit using native illumination setter");
        var custom = doc.getObject(light).getAsJsonObject("point_light");
        check(custom.equals(object("""
                {"color":"#FF3322","energy":2.75,"range":9.5}
                """)), "edited color uses canonical hex");
        check(!doc.setPointLight(light, "#FF3322", Double.NaN, 9.5)
                && !doc.setPointLight(light, "#FF3322", 2.75, Double.POSITIVE_INFINITY),
                "setter cannot persist NaN or infinity");
        check(doc.undo() && doc.getObject(light).getAsJsonObject("point_light").equals(initialLight.getAsJsonObject("point_light")),
                "undo returns default illumination after valid edit");
        check(doc.redo() && doc.getObject(light).getAsJsonObject("point_light").equals(custom),
                "redo restores authored illumination");
        for (String invalid : List.of(
                "{\"color\":\"#ABC\",\"energy\":2.75,\"range\":9.5}",
                "{\"color\":\"#FF3322\",\"energy\":4.001,\"range\":9.5}",
                "{\"color\":\"#FF3322\",\"energy\":-0.001,\"range\":9.5}",
                "{\"color\":\"#FF3322\",\"energy\":2.75,\"range\":0.249}",
                "{\"color\":\"#FF3322\",\"energy\":2.75,\"range\":30.001}",
                "{\"color\":\"#FF3322\",\"energy\":\"2.75\",\"range\":9.5}",
                "{\"color\":\"#FF3322\",\"energy\":2.75,\"range\":9.5,\"extra\":false}")) {
            var candidate = doc.snapshot();
            lightRecord(candidate).add("point_light", object(invalid));
            check(!new Game3DNativeDocument().load(candidate), "reject out-of-contract light settings " + invalid);
        }
        for (String boundary : List.of(
                "{\"color\":\"#abcdef\",\"energy\":0,\"range\":0.25}",
                "{\"color\":\"#ABCDEF\",\"energy\":4,\"range\":30}")) {
            var candidate = doc.snapshot();
            lightRecord(candidate).add("point_light", object(boundary));
            check(new Game3DNativeDocument().load(candidate), "accept finite boundary " + boundary);
        }
        Path saved = output.resolve("light-authoring.json");
        check(doc.save(saved), "save edited light");
        var loaded = new Game3DNativeDocument();
        check(loaded.open(saved) && loaded.snapshot().equals(doc.snapshot()), "restore exact nested light settings");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Luz acesa", loaded), "store active and visible scene");
        check(loaded.updateObject(light, object("{\"active\":false}")), "disable emission");
        addVariant(collection, 1, 2, "Luz inativa", loaded);
        check(loaded.updateObject(light, object("{\"active\":true,\"visible\":false}")), "hide active light");
        addVariant(collection, 2, 3, "Luz oculta", loaded);
        check(loaded.delete(light), "remove test light");
        addVariant(collection, 3, 4, "Sem luz criada", loaded);

        Path zip = output.resolve("point-light.zip");
        GodotSceneCollectionArchive.write(zip, collection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "ZIP preserves light settings and each state");
        }
        System.out.println("PASS: native point-light creation, bounded schema, exact save/reopen and portable export.");
    }

    private static JsonObject lightRecord(JsonObject scene) {
        return scene.getAsJsonArray("objects").get(1).getAsJsonObject();
    }
    private static void addVariant(Game3DSceneCollection collection, int prior, int id,
                                   String name, Game3DNativeDocument doc) {
        check(collection.duplicate(prior, name) == id && collection.replaceScene(id, doc.snapshot()), "store scene " + name);
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
