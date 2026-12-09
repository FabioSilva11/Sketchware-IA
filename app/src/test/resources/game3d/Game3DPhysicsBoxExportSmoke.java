package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/** Real Java authoring and export regression for dynamic world boxes. */
public final class Game3DPhysicsBoxExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]), fixture = Path.of(args[2]);
        Path vault = Files.createDirectory(output.resolve("physics-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "older scene without physics boxes still opens");
        check(doc.insert("platform", 0, 1, 0) == 1 &&
                doc.transform(1, new double[]{0,1,0}, new double[]{0,0,0}, new double[]{5,1,5}), "authored static platform");
        int rigid = doc.insert("physics_box", 0, 1, 0);
        check(rigid == 2, "insert native Corpo físico");
        var initial = doc.getObject(rigid);
        check(initial.get("active").getAsBoolean() && initial.get("visible").getAsBoolean(), "active and visible on insertion");
        check(initial.getAsJsonArray("position").get(1).getAsDouble() == 4, "body insertion raises Y by three meters");
        check(initial.getAsJsonObject("rigid_body").equals(object("{\"mass\":1,\"gravity\":true}")), "native defaults");
        check(doc.transform(rigid, new double[]{0,4,0}, new double[]{0,30,0}, new double[]{1,2,1.5}),
                "edit native nonuniform size and pose");
        check(!doc.updateObject(rigid, object("{\"parent_id\":1}")) &&
                !doc.updateObject(1, object("{\"parent_id\":2}")), "solver world body is a childless root");
        check(doc.insert("cube", 12, 0, 0) == 3, "position reporter witness, outside collision area");
        Game3DModelAssets.Asset model;
        try (var stream = Files.newInputStream(fixture)) {
            model = new Game3DModelAssets(vault).importGlb(stream, "Modelo e física.glb");
        }
        check(doc.insertModel(model.id(), model.displayName(), 40, 0, 40) == 4, "exercise pre-staged GLB");
        check(doc.setPhysicsBox(rigid, 7.5, true), "author mass and gravity with native setter");
        check(!doc.setPhysicsBox(rigid, Double.NaN, true) && !doc.setPhysicsBox(rigid, Double.POSITIVE_INFINITY, true),
                "native setter refuses nonfinite mass");
        check(doc.undo() && doc.getObject(rigid).getAsJsonObject("rigid_body").get("mass").getAsDouble() == 1,
                "undo restores default mass");
        check(doc.redo() && doc.getObject(rigid).getAsJsonObject("rigid_body").get("mass").getAsDouble() == 7.5,
                "redo restores edited mass");
        for (String bad : List.of("{\"mass\":0.09,\"gravity\":true}", "{\"mass\":100.1,\"gravity\":true}",
                "{\"mass\":7.5,\"gravity\":\"true\"}", "{\"mass\":7.5}", "{\"mass\":\"7.5\",\"gravity\":true}")) {
            check(!new Game3DNativeDocument().load(settings(doc.snapshot(), bad)), "reject strict body settings " + bad);
        }
        for (String op : List.of("set_xyz", "move_xyz")) {
            var program = object("""
                {"start":[{"op":"%s","args":[2,{"op":"number","args":[0]},{"op":"number","args":[0]},
                  {"op":"number","args":[0]}]}]}
                """.formatted(op));
            check(!doc.setProgram(program), "world pose writes must not target physics body: " + op);
        }
        check(doc.setProgram(object("""
            {"update":[{"op":"set_xyz","args":[3,
              {"op":"add","args":[{"op":"get_x","args":[2]},{"op":"number","args":[12]}]},
              {"op":"get_y","args":[2]},{"op":"get_z","args":[2]}]}]}
            """)), "typed position reporters may read live body");
        Path authoring = output.resolve("physics-box-scene.json");
        check(doc.save(authoring), "save authoring");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(authoring) && reopened.snapshot().equals(doc.snapshot()), "reopen exact physics settings and typed program");
        var collection = new Game3DSceneCollection();
        check(reopened.setPhysicsBox(rigid, 100, true), "accept and export maximum mass with gravity");
        check(collection.fromSingle("Gravidade ligada", reopened), "store active dynamic scene");
        check(reopened.setPhysicsBox(rigid, 0.1, false), "accept and export minimum mass with no gravity");
        add(collection, 1, 2, "Gravidade desligada", reopened);
        check(reopened.updateObject(rigid, object("{\"active\":false}")), "disable body");
        add(collection, 2, 3, "Inativo", reopened);
        check(reopened.updateObject(rigid, object("{\"visible\":false,\"active\":true}")), "hide active body");
        add(collection, 3, 4, "Oculto", reopened);
        Path zip = output.resolve("physics-box.zip");
        GodotSceneCollectionArchive.write(zip, collection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "ZIP preserves authoring, never simulator velocity");
        }
        System.out.println("PASS: native body settings, bounded validation, typed readers/writers, exact save/reopen and real ZIP.");
    }

    private static JsonObject settings(JsonObject scene, String settings) {
        scene.getAsJsonArray("objects").get(1).getAsJsonObject().add("rigid_body", object(settings));
        return scene;
    }
    private static void add(Game3DSceneCollection collection, int prior, int id, String title, Game3DNativeDocument doc) {
        check(collection.duplicate(prior, title) == id && collection.replaceScene(id, doc.snapshot()), "store " + title);
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void check(boolean ok, String title) { if (!ok) throw new AssertionError(title); }
}
