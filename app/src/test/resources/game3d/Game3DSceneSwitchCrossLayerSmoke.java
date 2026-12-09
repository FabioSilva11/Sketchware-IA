package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Compile as the other archive smoke fixtures. Args: output directory and main Android assets directory. */
public final class Game3DSceneSwitchCrossLayerSmoke {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]), assets = Path.of(args[1]);
        var project = new Game3DSceneCollection();
        check(project.fromSingle("Prévia selecionada", blank()), "create scene 1");
        check(project.create("Início oficial") == 2 && project.create("Descartar") == 3
                && project.create("Passagem") == 4 && project.create("Descartar também") == 5
                && project.create("Final") == 6, "assign stable, noncontiguous scene IDs");
        check(project.deleteScene(3) && project.deleteScene(5) && project.makeInitial(2), "configure package startup");

        var start = blank();
        check(start.insert("hud_button", 0, 0, 0) == 1 && start.insert("cube", 4, 0, 0) == 2,
                "start has a real HUD button and a world object whose ID is 2");
        check(start.setProgram(json("""
            {"button_press":[{"op":"switch_scene","args":[4]}]}
            """)) && project.replaceScene(2, start.snapshot()), "explicit HUD link to scene 4");
        check(project.rename(4, "Passagem renomeada"), "rename destination after authoring link");

        var passage = blank();
        check(passage.insert("character", -5, 0, 0) == 1 && passage.insert("trigger_box", 0, 1, 0) == 2,
                "author an actual trigger");
        check(passage.transform(2, new double[]{0,1,0}, new double[]{0,0,0}, new double[]{2,2,4}),
                "trigger crosses player path");
        int floor = passage.insert("plane", 0, -0.025, 0);
        check(floor == 3 && passage.transform(floor, new double[]{0,-0.025,0}, new double[3], new double[]{16,1,16}),
                "floor for physical trigger test");
        check(passage.setProgram(json("""
            {"trigger_enter":[{"op":"switch_scene","args":[6]}]}
            """)) && project.replaceScene(4, passage.snapshot()), "link physical trigger to scene 6");

        var end = blank();
        check(end.insert("hud_button", 0, 0, 0) == 1 && end.insert("cube", 11, 0, 0) == 2, "final witnesses");
        check(end.setProgram(json("""
            {"button_press":[{"op":"switch_scene","args":[2]},
              {"op":"set_xyz","args":[2,{"op":"divide","args":[{"op":"number","args":[3]},{"op":"number","args":[0]}]},
                                         {"op":"number","args":[0]},{"op":"number","args":[0]}]}]}
            """)) && project.replaceScene(6, end.snapshot()), "request transition then fail same event");
        var collection = project.snapshot();
        for (int invalid : new int[]{2, 3}) {
            var malformed = start.snapshot();
            malformed.add("program", json("""
                {"button_press":[{"op":"switch_scene","args":[%d]}]}
                """.formatted(invalid)));
            check(!project.replaceScene(2, malformed) && project.snapshot().equals(collection),
                    "reject self or absent ID without mutating the live collection: " + invalid);
        }
        check(!project.deleteScene(4) && project.snapshot().equals(collection),
                "reject deletion of a scene still referenced by an authored block");

        Path authored = out.resolve("scene-switch-authoring.json");
        check(project.save(authored), "save authored collection");
        var reopened = new Game3DSceneCollection();
        check(reopened.open(authored) && reopened.snapshot().equals(collection), "exact native reopen");

        Path zip = out.resolve("scene-switch.zip");
        GodotSceneCollectionArchive.write(zip, reopened, name -> Files.newInputStream(assets.resolve(name)));
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(archive.getInputStream(
                 archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)), java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(collection), "ZIP preserves stable IDs, links and startup");
        }
        System.out.println("PASS: exact Java authored scene-switch collection and real ZIP.");
    }

    private static Game3DNativeDocument blank() {
        var doc = new Game3DNativeDocument();
        check(doc.load(json("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "open blank native scene");
        return doc;
    }

    private static JsonObject json(String source) { return JsonParser.parseString(source).getAsJsonObject(); }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
}
