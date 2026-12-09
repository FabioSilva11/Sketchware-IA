package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DFloatingProjectSmoke {
    public static void main(String[] args) throws Exception {
        var scene = new Game3DNativeDocument();
        check(scene.load(JsonParser.parseString(
                "{\"version\":4,\"next_id\":1,\"objects\":[],\"goal\":null,\"scripts\":{}}")
                .getAsJsonObject()), "load empty test scene");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Cena de teste", scene), "build canonical scene collection");
        var canonical = collection.snapshot();
        Path path = Path.of(args[0]).resolve("floating-project.json");
        var v1 = new JsonObject();
        v1.addProperty("format", "sketchware-3d-authoring");
        v1.addProperty("version", 1);
        v1.add("collection", canonical);
        v1.add("source_code", new JsonArray());
        Files.writeString(path, v1.toString());
        check(GameSourceProject3d.open(path).runtimeCollection().equals(canonical), "read older wrapper");
        var v2 = v1.deepCopy();
        v2.addProperty("version", 2);
        v2.add("floating_blocks", new JsonArray());
        Files.writeString(path, v2.toString());
        check(GameSourceProject3d.open(path).runtimeCollection().equals(canonical), "empty v2 has no runtime data");
        var draft = GameSourceProject3d.open(path);
        int id = draft.initialId();
        var islands = JsonParser.parseString("""
                [{"x":25,"y":250,"root":4,"blocks":[{"id":4,"op":"move_xyz","args":["","0","0","0"],"next":-1,"first":-1,"second":-1}]}]
                """).getAsJsonArray();
        draft.writeFloating(id, "start", islands);
        check(draft.readFloating(id, "update").isEmpty(), "never leak into a different event");
        check(draft.copy().readFloating(id, "start").equals(islands), "project copy includes the event draft");
        check(draft.runtimeCollection().equals(canonical), "floating cannot change runtime even before saving");
        draft.save(path);
        var reopened = GameSourceProject3d.open(path);
        check(reopened.readFloating(id, "start").equals(islands), "floating position/structure survives one atomic save");
        check(reopened.runtimeScene(id).getAsJsonObject("scripts").isEmpty(), "floating is never executable");
        int duplicate = reopened.duplicateScene(id, "Cópia");
        check(duplicate != 0 && reopened.readFloating(duplicate, "start").equals(islands), "duplicate inherits draft");
        reopened.writeFloating(duplicate, "start", new JsonArray());
        check(reopened.readFloating(id, "start").equals(islands), "duplicate draft edits do not alter source");
        reopened.writeFloating(duplicate, "update", islands);
        check(reopened.deleteScene(duplicate), "delete duplicated scene");
        reopened.save(path);
        check(GameSourceProject3d.open(path).readFloating(id, "start").equals(islands),
                "no orphan floating records are emitted by deleted scenes");
        var broken = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        var stored = broken.getAsJsonArray("floating_blocks").get(0).getAsJsonObject();
        stored.addProperty("scene_id", duplicate);
        Files.writeString(path, broken.toString());
        try {
            reopened.save(path);
            throw new AssertionError("invalid prior drafts must not be overwritten");
        } catch (IOException expected) {
            check(Files.readString(path).equals(broken.toString()), "missing scene data preserved");
        }
        v2.add("unexpected", new JsonObject());
        Files.writeString(path, v2.toString());
        try {
            GameSourceProject3d.open(path);
            throw new AssertionError("unknown envelope keys must be rejected without rewriting");
        } catch (IOException expected) {
            check(Files.readString(path).equals(v2.toString()), "invalid original bytes preserved");
        }
        System.out.println("PASS: v1 compatibility, v2 authoring metadata exclusion, invalid project preserved");
    }
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
