package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DParticlesSmoke {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]), assets = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        check(doc.load(json("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "blank");
        int id = doc.insert("particles_3d", 0, 1, 0);
        check(id == 1, "insert Partículas 3D");
        int cube = doc.insert("cube", 0, 0, 3);
        var authored = json("""
            {"emitter":{"amount":24,"lifetime":2.5,"speed":4.0,"size":0.18,"color":"#FF4530","gravity_y":-2.0,"spread":27.0,"loop":false}}
            """);
        check(!doc.updateObject(cube, authored), "emitter-only field");
        check(doc.updateObject(id, authored), "author settings");
        var malformed = authored.deepCopy();
        malformed.getAsJsonObject("emitter").addProperty("amount", 97);
        check(!doc.updateObject(id, malformed), "reject above 96");
        malformed.getAsJsonObject("emitter").addProperty("amount", 24.5);
        check(!doc.updateObject(id, malformed), "reject fractional count");
        check(doc.undo() && doc.getObject(id).getAsJsonObject("emitter").get("loop").getAsBoolean(), "one-undo restores default");
        check(doc.redo(), "redo");
        check(doc.save(out.resolve("particles.json")), "save");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(out.resolve("particles.json")) && reopened.snapshot().equals(doc.snapshot()), "reopen exact");
        for (int n = 1; n < 8; n++) check(reopened.insert("particles_3d", n, 1, 0) > 0, "valid count");
        check(reopened.insert("particles_3d", 20, 1, 0) == 0, "scene limit");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Partículas", doc), "pack");
        var vault = Files.createTempDirectory(out, "particles-assets");
        Path zip = out.resolve("particulas-3d.zip");
        GodotSceneCollectionArchive.write(zip, collection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "exact ZIP authoring state");
        }
        System.out.println("PASS: Java particle defaults, edits, limits, persistence and Godot ZIP.");
    }
    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
}
