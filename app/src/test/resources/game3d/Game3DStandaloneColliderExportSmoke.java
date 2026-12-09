package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Native editor -> project persistence -> Java export with a standalone box collider. */
public final class Game3DStandaloneColliderExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]), fixture = Path.of(args[2]);
        Path vault = Files.createDirectory(output.resolve("collider-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "start using backward-compatible scene schema");
        check(doc.insert("camera", 6, 3, -4) == 1 &&
                doc.transform(1, new double[]{6,3,-4}, new double[]{-23,37,8}, new double[]{1,1,1}) &&
                doc.updateObject(1, object("{\"active\":true}")), "insert unrelated active camera");
        check(doc.insert("point_light", -5, 0, -6) == 2, "insert unrelated light");
        check(doc.insert("platform", -8, 1, 5) == 3, "insert existing solid platform");
        Game3DModelAssets.Asset model;
        try (var stream = Files.newInputStream(fixture)) {
            model = new Game3DModelAssets(vault).importGlb(stream, "Modelo com colisores independentes.glb");
        }
        check(doc.insertModel(model.id(), model.displayName(), 40, 0, 40) == 4, "insert pre-staged GLB");
        int collider = doc.insert("collider_box", 4, 1, 5);
        check(collider == 5, "insert standalone collider");
        var initial = doc.getObject(collider);
        check(initial.get("active").getAsBoolean() && initial.get("visible").getAsBoolean(), "new collider blocks by default");
        check(!initial.has("box_collider") && !initial.has("asset_id"), "standalone collider uses ordinary scale, not model fields");
        check(doc.transform(collider, new double[]{4,1,5}, new double[]{0,90,0}, new double[]{1,2,4}),
                "edit native dimensions and rotation");
        var shaped = doc.getObject(collider);
        check(doc.undo() && doc.getObject(collider).equals(initial), "undo restores original dimensions");
        check(doc.redo() && doc.getObject(collider).equals(shaped), "redo restores authored orientation and size");
        check(!doc.transform(collider, new double[]{4,1,5}, new double[]{0,90,0}, new double[]{1,0,4}),
                "reject degenerate collider dimensions");
        check(!doc.updateObject(collider, object("{\"parent_id\":3}")) &&
                !doc.updateObject(3, object("{\"parent_id\":5}")), "collider remains a childless root");
        check(doc.insert("hud_button", 0, 0, 0) == 6, "insert independently authored HUD button");
        check(doc.insert("character", -3, 0, -3) == 7, "insert distant playable character");
        check(doc.setProgram(object("""
            {"button_press":[{"op":"move_xyz","args":[5,
              {"op":"number","args":[0]},{"op":"number","args":[0]},{"op":"number","args":[5]}]}]}
            """)), "connect button event to Move XYZ block and explicit collider ID");
        Path saved = output.resolve("collider-authoring.json");
        check(doc.save(saved), "save native scene");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(saved) && reopened.snapshot().equals(doc.snapshot()), "reopen exact actor, optics, colliders and logic");

        var project = new Game3DSceneCollection();
        check(project.fromSingle("Colisor ativo", reopened), "store active collider variant");
        check(reopened.updateObject(collider, object("{\"active\":false}")), "disable collider");
        addVariant(project, 1, 2, "Colisor desligado", reopened);
        check(reopened.updateObject(collider, object("{\"active\":true,\"visible\":false}")), "hide active collider");
        addVariant(project, 2, 3, "Colisor oculto", reopened);
        Path zip = output.resolve("standalone-collider.zip");
        GodotSceneCollectionArchive.write(zip, project, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(project.snapshot()), "ZIP preserves original authored states, not runtime mutation");
        }
        System.out.println("PASS: native independent collider, transform and history, save/reopen, real ZIP with GLB.");
    }

    private static void addVariant(Game3DSceneCollection collection, int prior, int id,
                                   String name, Game3DNativeDocument doc) {
        check(collection.duplicate(prior, name) == id && collection.replaceScene(id, doc.snapshot()), "store " + name);
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
