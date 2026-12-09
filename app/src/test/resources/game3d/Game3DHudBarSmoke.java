package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DHudBarSmoke {
    public static void main(String[] args) throws Exception {
        var doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("""
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{}}
                """).getAsJsonObject()), "initial blank scene");
        int first = doc.insert("hud_bar", 0, 0, 0);
        check(first == 1, "manual Barra HUD insertion");
        var patch = JsonParser.parseString("""
                {"hud_bar":{"value":35,"color":"#22CC55","x":120,"y":250,"width":400,"height":60}}
                """).getAsJsonObject();
        check(doc.updateObject(first, patch), "editable percentage and layout");
        var unchanged = doc.snapshot();
        var invalid = patch.deepCopy();
        invalid.getAsJsonObject("hud_bar").addProperty("value", 110);
        check(!doc.updateObject(first, invalid) && unchanged.equals(doc.snapshot()), "reject invalid percent");
        int text = doc.insert("hud_text", 0, 0, 0);
        check(text == 2 && !doc.updateObject(text, patch), "keep bar and text properties distinct");
        var program = JsonParser.parseString("""
                {"button_press":[{"op":"set_hud_bar","args":[1,{"op":"number","args":[30]}]}]}
                """).getAsJsonObject();
        check(doc.setProgram(program), "typed numeric bar event");
        var wrongTarget = program.deepCopy();
        wrongTarget.getAsJsonArray("button_press").get(0).getAsJsonObject().getAsJsonArray("args")
                .set(0, new com.google.gson.JsonPrimitive(text));
        check(!doc.setProgram(wrongTarget), "text is not a valid bar target");
        check(doc.insert("hud_button", 0, 0, 0) == 3, "author button manually");
        var reopened = new Game3DNativeDocument();
        check(reopened.load(JsonParser.parseString(doc.snapshot().toString()).getAsJsonObject())
                && reopened.getObject(first).get("hud_bar").equals(patch.get("hud_bar")), "exact round trip");
        if (args.length == 2) {
            var collection = new Game3DSceneCollection();
            check(collection.fromSingle("Barra HUD", reopened), "collect with authored bar");
            Path out = Path.of(args[0]), assets = Path.of(args[1]);
            Path vault = Files.createTempDirectory(out, "hud-bar-assets");
            Path archive = out.resolve("hud-bar.zip");
            GodotSceneCollectionArchive.write(archive, collection,
                    name -> Files.newInputStream(assets.resolve(name)), vault, vault);
            try (var zip = new ZipFile(archive.toFile());
                 var json = new java.io.InputStreamReader(zip.getInputStream(zip.getEntry(
                         GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
                check(JsonParser.parseReader(json).equals(collection.snapshot()), "export exact bar record");
            }
        }
        System.out.println("PASS: Java Barra HUD insertion, validation, round trip and optional export.");
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
