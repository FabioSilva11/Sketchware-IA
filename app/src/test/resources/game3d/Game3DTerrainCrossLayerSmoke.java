package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Author native relief and export a runnable Godot ZIP. Args: output dir and Android assets dir. */
public final class Game3DTerrainCrossLayerSmoke {
    public static void main(String[] args) throws Exception {
        var out = Path.of(args[0]);
        var assets = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        check(doc.load(json("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "open empty native scene");
        int terrain = doc.insert("terrain", 2, 1, -3);
        check(terrain == 1, "insert a terrain tile");
        var terrainData = doc.getObject(terrain).getAsJsonObject("terrain");
        check(terrainData.get("surface").getAsString().equals("grass")
                && terrainData.getAsJsonArray("heights").size() == 9, "new terrain is grass with nine controls");
        for (var height : terrainData.getAsJsonArray("heights")) {
            check(height.getAsDouble() == 0, "new terrain does not auto-apply relief");
        }
        check(doc.transform(terrain, new double[]{2,1,-3}, new double[]{0,37,0}, new double[]{2,1.25,1.5}),
                "terrain supports regular transform edits");
        check(doc.setTerrain(terrain, "grass", new double[]{0,1.5,0,-1,4,0,0,2,-2}),
                "author asymmetric grass relief with positive and negative controls");
        var authored = doc.snapshot();
        for (String malformed : new String[]{
                "{\"surface\":\"wood\",\"heights\":[0,0,0,0,0,0,0,0,0]}",
                "{\"surface\":\"grass\",\"heights\":[0,0,0,0,0,0,0,0]}",
                "{\"surface\":\"earth\",\"heights\":[0,0,0,0,0,0,0,0,-4.01]}",
                "{\"surface\":\"stone\",\"heights\":[0,0,0,0,0,0,0,0,\"4\"]}",
                "{\"surface\":\"grass\",\"heights\":[0,0,0,0,0,0,0,0,9]}",
                "{\"surface\":\"grass\",\"heights\":[0,0,0,0,0,0,0,0,1e500]}",
                "{\"surface\":\"grass\",\"heights\":[0,0,0,0,0,0,0,0,0],\"safe\":true}"}) {
            var bad = authored.deepCopy();
            bad.getAsJsonArray("objects").get(0).getAsJsonObject().add("terrain", json(malformed));
            check(!doc.load(bad) && doc.snapshot().equals(authored), "invalid payload rejected atomically: " + malformed);
        }
        var scene = out.resolve("terrain-native.json");
        check(doc.save(scene), "save terrain scene");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(scene) && authored.equals(reopened.snapshot()), "reopen exact relief and transform");
        var project = new Game3DSceneCollection();
        check(project.fromSingle("Relevo com grama", reopened), "store authored scene");
        Path zip = out.resolve("terrain.zip");
        GodotSceneCollectionArchive.write(zip, project, name -> Files.newInputStream(assets.resolve(name)));
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(archive.getInputStream(
                 archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(project.snapshot()), "archived authoring state unchanged");
        }
        System.out.println("PASS: native flat grass defaults, relief/transform, atomic validation and exact Java ZIP.");
    }

    private static JsonObject json(String source) { return JsonParser.parseString(source).getAsJsonObject(); }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
}
