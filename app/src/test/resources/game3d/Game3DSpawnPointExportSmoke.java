package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Creates a ZIP with unchanged and explicitly linked native spawn point variants. */
public final class Game3DSpawnPointExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]), fixture = Path.of(args[2]);
        Path vault = Files.createDirectory(output.resolve("spawn-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "v4 scene without a spawn point still opens");
        check(doc.insert("character", -4, 0, 2) == 1 && doc.transform(1,
                new double[]{-4,0,2}, new double[]{0,32,0}, new double[]{1,1,1}), "author independent character transform");
        check(doc.insert("camera", 6, 3, -4) == 2 && doc.transform(2,
                new double[]{6,3,-4}, new double[]{-23,37,8}, new double[]{1,1,1}) &&
                doc.updateObject(2, object("{\"active\":true}")), "author active camera");
        check(doc.insert("point_light", -7, 0, 3) == 3, "author independent point light");
        check(doc.insert("trigger_box", 40, 1, -7) == 4, "author independent trigger");
        Game3DModelAssets.Asset model;
        try (var stream = Files.newInputStream(fixture)) {
            model = new Game3DModelAssets(vault).importGlb(stream, "Modelo junto ao ponto inicial.glb");
        }
        check(doc.insertModel(model.id(), model.displayName(), 40, 0, 40) == 5, "exercise pre-staged GLB route");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Cena anterior", doc), "old no-marker variant");
        int marker = doc.insert("spawn_point", 4, 0, -4);
        check(marker == 6, "insert native spawn point");
        check(doc.getObject(marker).get("active").getAsBoolean() && doc.getObject(marker).get("visible").getAsBoolean(),
                "new marker is enabled by default");
        check(doc.insert("spawn_point", 5, 0, -6) == 0, "one marker per scene");
        check(!doc.getObject(1).has("spawn_point_id"), "placing a marker does not create an implicit link");
        add(collection, 1, 2, "Marcador sem vínculo", doc);
        check(!doc.setSpawnPoint(1, 3), "reject linking to a light");
        check(!doc.setSpawnPoint(1, 11), "reject linking to a missing ID");
        check(!doc.setSpawnPoint(3, 6), "only the Character can own the link");
        check(doc.setSpawnPoint(1, 6), "explicitly choose marker ID");
        check(doc.undo() && !doc.getObject(1).has("spawn_point_id"), "undo restores absence");
        check(doc.redo() && doc.getObject(1).get("spawn_point_id").getAsInt() == 6, "redo restores exact marker");
        check(!doc.delete(marker) && doc.getObject(marker) != null, "linked marker cannot be deleted");
        Path save = output.resolve("spawn-scene.json");
        check(doc.save(save), "save exact scene");
        var reopen = new Game3DNativeDocument();
        check(reopen.open(save) && reopen.snapshot().equals(doc.snapshot()), "reopen transform and optional ID unchanged");
        add(collection, 2, 3, "Marcador vinculado", reopen);

        check(reopen.updateObject(marker, object("{\"active\":false}")) && reopen.getObject(1).has("spawn_point_id"),
                "disable marker without silently clearing link");
        add(collection, 3, 4, "Vínculo inativo", reopen);
        check(reopen.updateObject(marker, object("{\"active\":true,\"visible\":false}")) &&
                reopen.getObject(1).get("spawn_point_id").getAsInt() == 6, "hide marker and keep link");
        add(collection, 4, 5, "Vínculo oculto", reopen);
        check(reopen.updateObject(marker, object("{\"visible\":true}")), "restore visibility");
        check(reopen.setSpawnPoint(1, 0) && !reopen.getObject(1).has("spawn_point_id"),
                "None selection removes the reference field");
        var deleteMarker = new Game3DNativeDocument();
        check(deleteMarker.load(reopen.snapshot()) && deleteMarker.delete(marker),
                "marker can be deleted only after unlinking");
        add(collection, 5, 6, "Marcador desvinculado", reopen);
        check(reopen.delete(1), "no Character remains");
        add(collection, 6, 7, "Marcador sem personagem", reopen);
        Path zip = output.resolve("spawn-point.zip");
        GodotSceneCollectionArchive.write(zip, collection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "ZIP roundtrips old and explicit marker states");
        }
        System.out.println("PASS: native spawned-location link, history and exact save/reopen across seven packed scenes.");
    }

    private static void add(Game3DSceneCollection collection, int prior, int id, String title, Game3DNativeDocument doc) {
        check(collection.duplicate(prior, title) == id && collection.replaceScene(id, doc.snapshot()), "store " + title);
    }
    private static JsonObject object(String text) { return JsonParser.parseString(text).getAsJsonObject(); }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
