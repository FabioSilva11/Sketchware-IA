package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DBoxColliderSmoke {
    public static void main(String[] args) throws Exception {
        var path = Path.of(args[0]);
        var root = Files.createTempDirectory(path, "box");
        var source = Path.of(args[1]);
        var assets = Path.of(args[2]);
        var store = new Game3DModelAssets(root);
        Game3DModelAssets.Asset model;
        try (var input = Files.newInputStream(source)) { model = store.importGlb(input, "Box physics.glb"); }
        var doc = new Game3DNativeDocument();
        int id = doc.insertModel(model.id(), model.displayName(), 0, 0, 4);
        var center = new double[]{0, 0.75, 0};
        var size = new double[]{2, 1.5, 1};
        check(!doc.setModelBoxCollider(id, center, new double[]{0, 1, 1}), "zero dimension refused");
        check(!doc.setModelBoxCollider(id, new double[]{Double.NaN, 0, 0}, size), "NaN refused");
        check(!doc.setModelBoxCollider(1, center, size), "primitive behavior unchanged");
        check(doc.setModelBoxCollider(id, center, size), "model box enabled");
        check(doc.getObject(id).getAsJsonObject("box_collider").getAsJsonArray("size").get(0).getAsDouble() == 2, "stored size");
        check(doc.undo() && !doc.getObject(id).has("box_collider"), "undo to old schema");
        check(doc.redo() && doc.getObject(id).has("box_collider"), "redo");
        JsonObject withBox = doc.snapshot();
        var without = new Game3DNativeDocument();
        check(without.load(withBox), "snapshot round trip");
        check(without.setModelBoxCollider(id, null, null) && !without.getObject(id).has("box_collider"), "disable removes optional field");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Sem colisão", without), "old-style model scene accepted");
        check(collection.duplicate(1, "Com colisão") == 2 && collection.replaceScene(2, doc.snapshot()), "second scene with box");
        GodotSceneCollectionArchive.write(path.resolve("collider.zip"), collection, name -> Files.newInputStream(assets.resolve(name)), root, root);
        System.out.println("PASS: box authoring validation, undo/redo, optional schema, and export");
    }
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
