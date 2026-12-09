package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

/** JVM half of the real Java -> exported ZIP -> Godot regression test. */
public final class Game3DAuthoredCharacterExportSmoke {
    private static final String PROGRAM = """
        {"update":[{"op":"if","args":[{"op":"and","args":[{"op":"button_pressed","args":[3]},
          {"op":"is_grounded","args":[2]}]}],"body":[{"op":"set_velocity","args":[2,
          {"op":"number","args":[0]},{"op":"add","args":[{"op":"number","args":[4]},
          {"op":"number","args":[3]}]},{"op":"number","args":[0]}]}]}]}
        """;
    private static final String EMPTY = """
        {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
        """;

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        check(doc.load(object(EMPTY)), "open blank authored scene");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Vazia", doc), "blank first scene");
        check(doc.insert("cube", -8, 0, -8) == 1, "insert a non-character");
        check(doc.insert("character", 2, 0, 3) == 2, "insert palette character");
        check(doc.insert("character", 0, 0, 0) == 0, "no second controllable character");
        check(doc.setCharacterControls(2, 7.25, 8.5), "edit speed and jump");
        check(!doc.getObject(1).has("character_controls"), "no settings on cube");
        check(!doc.setCharacterControls(1, 7, 8), "cannot put character settings on cube");
        check(!doc.setCharacterControls(2, 0, 8) && !doc.setCharacterControls(2, 7, 13),
                "settings must respect valid range");
        check(doc.insert("hud_button", 0, 0, 0) == 3, "place an authored HUD button");
        check(doc.rename(3, "Impulso"), "set authored button label");
        check(doc.insert("hud_joystick", 0, 0, 0) == 4, "place an authored HUD joystick");
        int floorId = doc.insert("plane", 0, -0.025, 0);
        check(floorId == 5 && doc.transform(floorId, new double[]{0, -0.025, 0},
                new double[]{0, 0, 0}, new double[]{16, 1, 16}), "author floor for motion tests");
        check(collection.duplicate(1, "Sem lógica") == 2 &&
                collection.replaceScene(2, doc.snapshot()), "unprogrammed HUD in the second scene");
        var unwired = doc.snapshot();
        for (String invalid : List.of("[]", "[1]", "[2]", "[4]", "[3.5]", "[\"3\"]", "[3,3]")) {
            var scene = unwired.deepCopy();
            var wrongWidget = object(PROGRAM);
            wrongWidget.getAsJsonArray("update").get(0).getAsJsonObject()
                    .getAsJsonArray("args").get(0).getAsJsonObject().getAsJsonArray("args").get(0)
                    .getAsJsonObject().add("args", JsonParser.parseString(invalid));
            scene.add("program", wrongWidget);
            reject(scene, "invalid button reference or argument shape: " + invalid);
        }
        for (String badSettings : List.of("{}", "{\"speed\":7}", "{\"speed\":\"7\",\"jump\":8}",
                "{\"speed\":7,\"jump\":8,\"extra\":true}")) {
            var scene = unwired.deepCopy();
            scene.getAsJsonArray("objects").get(1).getAsJsonObject().add("character_controls", object(badSettings));
            reject(scene, "invalid settings: " + badSettings);
        }
        check(doc.setProgram(object(PROGRAM)), "compose button AND floor condition with arithmetic and velocity");
        Path savedScene = output.resolve("character-scene.json");
        check(doc.save(savedScene), "save authored scene");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(savedScene) && reopened.snapshot().equals(doc.snapshot()), "preserve settings and complete block program");
        check(collection.duplicate(2, "Com lógica") == 3 &&
                collection.replaceScene(3, reopened.snapshot()), "programmed third scene");
        Path zip = output.resolve("authored-character.zip");
        GodotSceneCollectionArchive.write(zip, collection, name -> Files.newInputStream(assets.resolve(name)));
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection.snapshot()), "ZIP keeps blank, unprogrammed and composed scenes intact");
        }
        System.out.println("PASS: authoring, strict schema, persistence and exported Character collection.");
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void reject(JsonObject scene, String label) throws Exception {
        try { GodotSceneGraphValidator.validate(scene); }
        catch (GodotProjectArchive.InvalidSceneException expected) { return; }
        throw new AssertionError(label);
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
