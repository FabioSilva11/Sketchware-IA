package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DHudTextSchemaSmoke {
    public static void main(String[] args) throws Exception {
        var doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("""
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{}}
                """).getAsJsonObject()), "initial blank scene");
        int first = doc.insert("hud_text", 0, 0, 0);
        check(first > 0, "manual Texto HUD insertion");
        check(doc.insert("hud_text", 0, 0, 0) > first, "second independent Texto HUD");
        var patch = JsonParser.parseString("""
                {"hud_text":{"text":"Saída","color":"#33CCFF","x":120,"y":160,"width":460,"height":180}}
                """).getAsJsonObject();
        check(doc.updateObject(first, patch), "editable appearance and screen rectangle");
        var unchanged = doc.snapshot();
        var invalid = patch.deepCopy();
        invalid.getAsJsonObject("hud_text").addProperty("x", 900);
        check(!doc.updateObject(first, invalid) && unchanged.equals(doc.snapshot()), "reject offscreen without mutation");
        var reloaded = new Game3DNativeDocument();
        check(reloaded.load(JsonParser.parseString(doc.snapshot().toString()).getAsJsonObject()), "load round-trip");
        check(patch.get("hud_text").equals(reloaded.getObject(first).get("hud_text")), "exact settings after reopen");
        int group = doc.insert("group", 0, 0, 0);
        var parentPatch = new JsonObject();
        parentPatch.addProperty("parent_id", group);
        check(!doc.updateObject(first, parentPatch), "HUD is not a world child");
        check(!doc.updateObject(group, patch), "world objects do not receive screen layout");
        if (args.length == 2) {
            Path out = Path.of(args[0]), assets = Path.of(args[1]);
            var collection = new Game3DSceneCollection();
            check(collection.fromSingle("Texto HUD", reloaded), "collection with screen label");
            Path vault = Files.createTempDirectory(out, "hud-assets");
            Path archive = out.resolve("texto-hud-3d.zip");
            GodotSceneCollectionArchive.write(archive, collection,
                    name -> Files.newInputStream(assets.resolve(name)), vault, vault);
            try (var zip = new ZipFile(archive.toFile());
                 var json = new java.io.InputStreamReader(zip.getInputStream(zip.getEntry(
                         GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
                check(JsonParser.parseReader(json).equals(collection.snapshot()), "export preserves exact layout");
                check(zip.getEntry("game3d/scene_hud_overlay.gd") != null, "export includes overlay script");
            }
        }
        System.out.println("PASS: Java HUD insertion, validation, persistence and export when requested");
    }
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
