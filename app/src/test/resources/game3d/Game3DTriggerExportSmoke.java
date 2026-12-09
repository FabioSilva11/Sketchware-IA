package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Author a trigger in the native scene format and export actual Godot runtime assets. */
public final class Game3DTriggerExportSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        check(doc.load(object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "load pre-trigger empty scene");
        var blank = doc.snapshot();
        check(doc.insert("character", -5, 0, 0) == 1, "place playable character outside trigger");
        check(doc.insert("cube", 0, 0, 10) == 2, "place visible witness outside trigger");
        int trigger = doc.insert("trigger_box", 0, 1, 0);
        check(trigger == 3, "native trigger insertion");
        var initial = doc.getObject(trigger);
        check(initial.get("active").getAsBoolean() && initial.get("visible").getAsBoolean(),
                "new trigger is visible and active");
        check(doc.insert("trigger_box", 0, 1, 0) == 0, "one trigger per scene");
        check(!doc.updateObject(trigger, object("{\"parent_id\":2}")) &&
                !doc.updateObject(2, object("{\"parent_id\":3}")), "trigger is a childless root");
        check(doc.rename(trigger, "Porta de teste") &&
                doc.transform(trigger, new double[]{0,1,0}, new double[]{0,90,0}, new double[]{1,2,4}),
                "rename and author nonuniform rotated trigger");
        check(doc.insert("cube", 0, 1.8, 0.4) == 4 &&
                doc.transform(4, new double[]{0,1.8,0.4}, new double[]{0,0,0}, new double[]{0.1,0.1,0.1}),
                "overlap a static body inside the area but above the character path");
        int floorId = doc.insert("plane", 0, -0.025, 0);
        check(floorId == 5 && doc.transform(floorId, new double[]{0, -0.025, 0},
                new double[]{0, 0, 0}, new double[]{16, 1, 16}), "author floor for motion tests");
        var program = object("""
            {"trigger_enter":[{"op":"move_xyz","args":[2,
               {"op":"number","args":[1]},{"op":"number","args":[0]},{"op":"number","args":[0]}]}],
             "trigger_exit":[{"op":"move_xyz","args":[2,
               {"op":"number","args":[0]},{"op":"number","args":[0]},{"op":"number","args":[2]}]}]}
            """);
        check(doc.setProgram(program), "connect explicit effects to both native event names");
        check(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(program)).equals(program),
                "entry and exit connect to separate visual event lanes");
        Path authored = output.resolve("trigger-authoring.json");
        check(doc.save(authored), "persist trigger scene");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(authored) && reopened.snapshot().equals(doc.snapshot()),
                "open exact authored volume, identity, world transform and code");
        var project = new Game3DSceneCollection();
        check(project.fromSingle("Gatilho ativo", reopened), "store working scene");
        check(reopened.updateObject(trigger, object("{\"active\":false}")), "disable trigger");
        addVariant(project, 1, 2, "Gatilho inativo", reopened.snapshot());
        check(reopened.updateObject(trigger, object("{\"active\":true,\"visible\":false}")), "hide trigger");
        addVariant(project, 2, 3, "Gatilho oculto", reopened.snapshot());
        check(reopened.load(doc.snapshot()) && reopened.setProgram(null), "same active graph with no attached blocks");
        addVariant(project, 3, 4, "Sem blocos", reopened.snapshot());
        check(reopened.load(doc.snapshot()) && reopened.delete(1), "leave active trigger and events without actor");
        addVariant(project, 4, 5, "Sem personagem", reopened.snapshot());
        addVariant(project, 5, 6, "Vazia", blank);
        Path zip = output.resolve("trigger.zip");
        GodotSceneCollectionArchive.write(zip, project, name -> Files.newInputStream(assets.resolve(name)));
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(project.snapshot()), "ZIP preserves all original trigger and event states");
        }
        System.out.println("PASS: native trigger persistence, event lanes, and six distinct scenes in the actual ZIP.");
    }

    private static void addVariant(Game3DSceneCollection collection, int prior, int id, String name, JsonObject doc) {
        check(collection.duplicate(prior, name) == id && collection.replaceScene(id, doc), "store " + name);
    }
    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
}
