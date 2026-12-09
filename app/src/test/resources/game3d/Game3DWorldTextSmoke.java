package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DWorldTextSmoke {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]), assets = Path.of(args[1]);
        Game3DNativeDocument doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """).getAsJsonObject()), "blank");
        int first = doc.insert("world_text", 0, 1.5, -3);
        check(first == 1, "insert Texto 3D");
        int unrelated = doc.insert("cube", 1, 0, 3);
        check(doc.getObject(first).get("world_text").getAsString().equals("Texto"), "default");
        check(!doc.updateObject(unrelated, caption("Erro")), "caption field exclusive to Texto 3D");
        check(doc.updateObject(first, caption("Saída • Fase 1")), "edit");
        for (String invalid : new String[]{"", "   ", "linha\n2", "x".repeat(81), "\uD800"}) {
            check(!doc.updateObject(first, caption(invalid)), "strict Unicode caption");
        }
        check(doc.undo() && doc.getObject(first).get("world_text").getAsString().equals("Texto"), "undo");
        check(doc.redo(), "redo");
        check(doc.save(out.resolve("cena.json")), "save");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(out.resolve("cena.json")) && reopened.snapshot().equals(doc.snapshot()), "reopen");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Texto", reopened), "pack collection");
        var vault = Files.createTempDirectory(out, "world-text-assets");
        GodotSceneCollectionArchive.write(out.resolve("texto-3d.zip"), collection, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var zip = new ZipFile(out.resolve("texto-3d.zip").toFile());
             var reader = new java.io.InputStreamReader(zip.getInputStream(zip.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "ZIP preserves edited world text");
        }
        System.out.println("PASS: Java Texto 3D authoring, rejected captions, undo, reopen and Java-produced Godot ZIP.");
    }

    private static JsonObject caption(String value) {
        var patch = new JsonObject();
        patch.addProperty("world_text", value);
        return patch;
    }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
