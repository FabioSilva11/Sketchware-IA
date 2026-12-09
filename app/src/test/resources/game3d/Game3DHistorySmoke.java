package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DHistorySmoke {
    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        var doc = new Game3DNativeDocument();
        var initial = doc.snapshot();
        var floating = json("""
              {"start":[{"x":25,"y":250,"root":4,"blocks":[{"id":4,"op":"move_xyz","args":["1","1","0","0"],"next":-1,"first":-1,"second":-1}]}],
               "update":[{"x":60,"y":90,"root":8,"blocks":[{"id":8,"op":"move_xyz","args":["2","0","0","0"],"next":-1,"first":-1,"second":-1}]}]}
              """);
        check(doc.load(initial, floating), "load separate authoring baseline");
        check(!doc.canUndo() && doc.snapshot().equals(initial), "runtime snapshot has no islands");
        var program = json("""
              {"start":[{"op":"move_xyz","args":[1,{"op":"number","args":[1]},{"op":"number","args":[0]},{"op":"number","args":[0]}]}]}
              """);
        check(doc.setProgramAndFloating(program, "start", new JsonArray()), "attach a saved island");
        check(doc.floatingForEvent("start").isEmpty() && doc.getProgram().equals(program), "attachment updates both halves");
        check(doc.undo() && doc.getProgram().isEmpty() && doc.floatingSnapshot().equals(floating), "undo restores original island and removes AST");
        check(doc.redo() && doc.getProgram().equals(program) && doc.floatingForEvent("start").isEmpty()
                && doc.floatingForEvent("update").equals(floating.get("update")), "redo consumes just the attached island");
        check(doc.insert("cube", 0, 0, 0) == 4, "ordinary edit interleaves with paired history");
        check(doc.undo() && doc.getObject(4) == null && doc.getProgram().equals(program), "first undo only reverts cube");
        check(doc.undo() && doc.getProgram().isEmpty() && doc.floatingSnapshot().equals(floating), "second undo restores island");
        var changed = doc.floatingForEvent("start");
        changed.get(0).getAsJsonObject().addProperty("x", 120);
        check(doc.setProgramAndFloating(new JsonObject(), "start", changed) && !doc.canRedo(),
                "island-only edits clear redo");
        check(!doc.snapshot().has("program") && doc.floatingForEvent("start").equals(changed), "only authoring changes");
        check(doc.undo() && doc.floatingSnapshot().equals(floating), "island-only change is undoable");
        check(!doc.setProgramAndFloating(program, "not_an_event", changed)
                && doc.floatingSnapshot().equals(floating) && doc.canRedo(), "invalid event does not alter pair or redo");
        check(doc.setProgramAndFloating(new JsonObject(), "start", doc.floatingForEvent("start"))
                && !doc.canUndo() && doc.canRedo(), "unchanged pair does not alter history");
        check(doc.insert("cube", 0, 0, 0) == 5, "history keeps IDs monotonic");

        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Cena", doc), "build collection");
        var project = GameSourceProject3d.fromCollection(collection.snapshot());
        int id = project.initialId();
        check(project.replaceEditorScene(id, doc.snapshot(), doc.floatingSnapshot()), "capture editor pair");
        int duplicate = project.duplicateScene(id, "Cópia");
        check(duplicate != 0 && project.readFloatingScene(duplicate).equals(floating), "capture before duplicate");
        var malformed = floating.deepCopy();
        malformed.add("bad_event", changed);
        check(!project.replaceEditorScene(id, initial, malformed) && project.readScene(id).equals(doc.snapshot())
                && project.readFloatingScene(id).equals(floating), "invalid authoring cannot partially replace graph");
        var file = Files.createTempDirectory("game3d-history").resolve("project.json");
        try {
            project.save(file);
            var reopened = GameSourceProject3d.open(file);
            check(reopened.readFloatingScene(id).equals(floating) && reopened.runtimeScene(id).equals(doc.snapshot()),
                    "reload preserves islands while runtime excludes their JSON");
            if (args.length != 0) verifyArchive(reopened, file.getParent(), Path.of(args[0]));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.getParent());
        }

        check(doc.load(initial) && doc.floatingSnapshot().isEmpty() && !doc.canUndo() && !doc.canRedo(),
                "loading a scene without authoring resets paired history and prevents cross-scene leaks");
        System.out.println("Game3DHistorySmoke PASS");
    }

    private static void verifyArchive(GameSourceProject3d reopened, Path directory, Path assets) throws Exception {
        var runtime = new Game3DSceneCollection();
        check(runtime.load(reopened.runtimeCollection()), "load runtime collection");
        var archive = directory.resolve("history.zip");
        try {
            GodotSceneCollectionArchive.write(archive, runtime,
                    name -> Files.newInputStream(assets.resolve(name)), directory, directory);
            try (var zip = new ZipFile(archive.toFile());
                 var in = zip.getInputStream(zip.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY))) {
                var serialized = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                check(json(serialized).equals(runtime.snapshot()) && !serialized.contains("floating_blocks"),
                        "actual Godot archive is runtime-only");
            }
        } finally {
            Files.deleteIfExists(archive);
        }
    }
}
