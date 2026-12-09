package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DModelPortabilitySmoke {
    private static void check(boolean valid) { if (!valid) throw new AssertionError(); }

    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]);
        var fixture = Path.of(args[1]);
        var assets = Path.of(args[2]);
        var store = new Game3DModelAssets(root);
        Game3DModelAssets.Asset model;
        try (var source = Files.newInputStream(fixture)) {
            model = store.importGlb(source, "A pirâmide.glb");
        }
        check(model.displayName().equals("A pirâmide"));
        check(java.util.Arrays.equals(Game3DModelAssets.renderBytes(store, model.id()), Files.readAllBytes(fixture)));
        check(Game3DModelAssets.renderBytes(store, "../PiramideQA").length == 0);
        var document = new Game3DNativeDocument();
        int id = document.insertModel(model.id(), model.displayName(), 0, 0, 4);
        check(id > 0);
        check(document.undo() && document.getObject(id) == null);
        check(document.redo() && document.getObject(id).get("asset_id").getAsString().equals(model.id()));
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Arena", document));
        check(collection.duplicate(1, "Arena 2") > 1);
        Path exported = root.resolve("export.zip");
        GodotSceneCollectionArchive.write(exported, collection, name -> Files.newInputStream(assets.resolve(name)), root, root);
        try (var zip = new ZipFile(exported.toFile())) {
            var map = zip.stream().filter(e -> e.getName().startsWith("game3d-models/")).toList();
            check(map.size() == 1 && map.get(0).getName().equals("game3d-models/" + model.id() + ".glb"));
            check(java.util.Arrays.equals(zip.getInputStream(map.get(0)).readAllBytes(), Files.readAllBytes(fixture)));
        }
        var prior = Files.readAllBytes(exported);
        Files.delete(model.path());
        check(Game3DModelAssets.renderBytes(store, model.id()).length == 0);
        try {
            GodotSceneCollectionArchive.write(exported, collection, name -> Files.newInputStream(assets.resolve(name)), root, root);
            throw new AssertionError("Missing GLB replaced existing export");
        } catch (IOException expected) {
            check(java.util.Arrays.equals(prior, Files.readAllBytes(exported)));
        }
        Files.writeString(root.resolve("model-id.txt"), model.id());
        System.out.println("PASS: bounded GLB import, undo/redo, ZIP deduplication, failed export leaves prior ZIP.");
    }
}
