package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Game3DAddSourceSmoke {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        check(doc.insert("hud_button", 0, 0, 0) == 4, "author one HUD button");
        JsonObject syntax = JsonParser.parseString("""
                {"start":[{"op":"repeat","args":[{"op":"number","args":[2]}],"body":[
                    {"op":"set_xyz","args":[1,{"op":"number","args":[0]},{"op":"number","args":[0]},{"op":"number","args":[0]}]},
                    {"op":"add_source","args":["// meu código original\nmove(1, 3, 0, -1);"]},
                    {"op":"move_xyz","args":[1,{"op":"number","args":[-1]},{"op":"number","args":[0]},{"op":"number","args":[1]}]}
                ]}],
                  "button_press":[{"op":"add_source","args":["move(1, 0, 0, 3);"]}]}
                """.replace("original\nmove", "original\\nmove")).getAsJsonObject();
        check(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(syntax)).equals(syntax), "native round trip");
        check(doc.setProgram(syntax), "preserve authored program");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Cena com bloco", doc), "store authoring");
        int id = collection.duplicate(1, "Segunda cena");
        var draft = GameSourceProject3d.fromCollection(collection.snapshot());
        check(!draft.hasLegacySource(), "new Add Source projects do not show drawer legacy entry");
        check(!draft.runtimeScene(id).toString().contains("add_source"), "typed button event is lowered");
        try {
            draft.writeSource(1, "button_press", "move(4, 1, 0, 0);");
            throw new AssertionError("raw movement accepted HUD button target");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("objeto #4"), "reports invalid HUD target");
        }
        var badAuthoring = doc.snapshot();
        badAuthoring.getAsJsonObject("program").getAsJsonArray("button_press").get(0)
                .getAsJsonObject().getAsJsonArray("args")
                .set(0, new com.google.gson.JsonPrimitive("set_position(4, 1, 0, 0);"));
        try {
            GameSource3d.lower(badAuthoring);
            throw new AssertionError("lowering embedded source accepted HUD button target");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("Ao pressionar") && expected.getMessage().contains("objeto #4"),
                    "reports event and invalid HUD target");
        }
        draft.writeSource(1, "start", "move(1, 0, 7, 0);");
        draft.writeSource(1, "button_press", "move(1, 0, 0, 5);");
        Path project = dir.resolve("scene-collection-v1.json");
        draft.save(project);
        var loaded = GameSourceProject3d.open(project);
        check(loaded.hasLegacySource(), "legacy entry remains reachable for older projects");
        check(loaded.readSource(1, "button_press").equals("move(1, 0, 0, 5);"), "saved button source survives open");
        check(loaded.readScene(1).getAsJsonObject("program").equals(syntax), "raw source survives reopening");
        check(loaded.readScene(id).getAsJsonObject("program").equals(syntax), "duplication keeps authored block");
        var body = loaded.runtimeScene(id).getAsJsonObject("program").getAsJsonArray("start").get(0)
                .getAsJsonObject().getAsJsonArray("body");
        check(body.size() == 3 && body.get(1).getAsJsonObject().get("op").getAsString().equals("move_xyz"), "patch nested body in exact order");
        check(body.get(1).getAsJsonObject().getAsJsonArray("args").get(1).getAsJsonObject()
                .getAsJsonArray("args").get(0).getAsDouble() == 3, "the authored motion is the middle statement");
        check(loaded.runtimeScene(1).getAsJsonObject("program").getAsJsonArray("start").size() == 2, "legacy source still runs after visual sequence");
        check(loaded.runtimeScene(1).getAsJsonObject("program").getAsJsonArray("button_press").size() == 2,
                "button source runs after the visual sequence");
        var runtime = new Game3DSceneCollection();
        check(runtime.load(loaded.runtimeCollection()), "valid exported collection");
        check(!runtime.snapshot().toString().contains("add_source"), "lower all scenes even without legacy source");
        Path assets = Path.of(args[0]);
        Path zipPath = dir.resolve("game.zip");
        GodotSceneCollectionArchive.write(zipPath, runtime, name -> Files.newInputStream(assets.resolve(name)));
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            String serialized = new String(zip.getInputStream(zip.getEntry("scene-collection-v1.json")).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            check(serialized.contains("move_xyz") && !serialized.contains("add_source")
                    && !serialized.contains("meu código original"), "ZIP packs only typed instructions");
        }
        byte[] prior = Files.readAllBytes(zipPath);
        try {
            GodotSceneCollectionArchive.write(zipPath, collection, name -> Files.newInputStream(assets.resolve(name)), dir, dir);
            throw new AssertionError("direct archive of authoring program accepted");
        } catch (IOException expected) {
            check(java.util.Arrays.equals(prior, Files.readAllBytes(zipPath)), "existing ZIP untouched");
        }
        try {
            GameSource3d.compile("OS.execute();", java.util.Set.of(1));
            throw new AssertionError("arbitrary API accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().startsWith("Linha 1"), "explicit validation error");
        }
        System.out.println("PASS: connected Add Source retained, lowered in nested order, stripped from ZIP; legacy source preserved.");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
