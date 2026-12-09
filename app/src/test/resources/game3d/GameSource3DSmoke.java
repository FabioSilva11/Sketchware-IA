package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class GameSource3DSmoke {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws IOException {
        var scenes = new Game3DSceneCollection();
        var document = new Game3DNativeDocument();
        check(document.setProgram(JsonParser.parseString("""
                {"start":[{"op":"set_var","args":["x",{"op":"number","args":[0]}]}]}
                """).getAsJsonObject()));
        check(scenes.fromSingle("Entrada", document));
        Path file = Path.of(args[0]);
        check(scenes.save(file));
        String canonical = Files.readString(file);

        var project = GameSourceProject3d.open(file);
        check(Files.readString(file).equals(canonical));
        check(project.readScene(1).equals(document.snapshot()));
        var empty = new Game3DSceneCollection();
        check(GameSource3d.compose(empty.readScene(empty.create("Vazia")), "start", "// empty")
                .get("program") == null);
        String source = "// ação 🎮\r\nset_position(1, 2, 0, -4);\nmove(1, .5, 0e1, 0);\r\n";
        project.writeSource(1, "start", source);
        project.save(file);
        project = GameSourceProject3d.open(file);
        check(project.readSource(1, "start").equals(source));
        check(project.readScene(1).equals(document.snapshot()));
        var program = project.runtimeScene(1).getAsJsonObject("program").getAsJsonArray("start");
        check(program.size() == 3 && program.get(0).getAsJsonObject().get("op").getAsString().equals("set_var"));
        check(program.get(1).getAsJsonObject().get("op").getAsString().equals("set_xyz"));
        check(program.get(2).getAsJsonObject().get("op").getAsString().equals("move_xyz"));
        check(!project.runtimeCollection().toString().contains("source_code"));

        int copy = project.duplicateScene(1, "Cópia");
        check(project.readSource(copy, "start").equals(source));
        project.writeSource(copy, "update", "move(1, -.25, 2, 1e-3);");
        check(project.readSource(1, "update").isEmpty());
        check(project.runtimeScene(copy).getAsJsonObject("program").getAsJsonArray("update").size() == 1);
        try {
            project.writeSource(1, "start", "// comment\nmove(999, 1, 2, 3);");
            throw new AssertionError("Missing target accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("2"));
        }
        for (String bad : new String[] {"set_position(1, 1001, 0, 0);", "move(1, 2001, 0, 0);", "move(1, 1e999, 0, 0);", "move(1, NaN, 0, 0);",
                "move(1, 1, 2, 3); move(1, 1, 2, 3);", "move(1, 1, 2, 3)", "\ud800"}) {
            try {
                project.writeSource(1, "start", bad);
                throw new AssertionError("Invalid source accepted");
            } catch (IllegalArgumentException expected) { }
        }
        check(project.readSource(1, "start").equals(source));

        check(project.deleteScene(copy));
        check(project.createScene("Novo") > copy);
        project.writeSource(1, "start", "");
        project.save(file);
        check(new Game3DSceneCollection().open(file));

        Files.writeString(file, "{\"format\":\"bad\",\"format\":\"bad\"}");
        try {
            project.save(file);
            throw new AssertionError("Overwrote an invalid file");
        } catch (IOException expected) {
            check(Files.readString(file).equals("{\"format\":\"bad\",\"format\":\"bad\"}"));
        }
        if (args.length > 1) writeTestGame(file.getParent(), Path.of(args[1]));
        System.out.println("PASS: authoring persistence, isolated scenes, validated AST, unchanged visual blocks, damaged file preservation.");
    }

    /** Verifies the very same archive writer used by Android, not only the intermediate JSON. */
    private static void writeTestGame(Path working, Path assets) throws IOException {
        var scenes = new Game3DSceneCollection();
        check(scenes.fromSingle("Inicial original", new Game3DNativeDocument()));
        var authoring = GameSourceProject3d.fromCollection(scenes.snapshot());
        int copy = authoring.duplicateScene(1, "Cena inicial");
        check(authoring.makeInitial(copy));
        authoring.writeSource(copy, "start", "set_position(1, 3, 0, 0);\nmove(1, 2, 0, 0);");
        var projection = new Game3DSceneCollection();
        check(projection.load(authoring.runtimeCollection()));
        GodotSceneCollectionArchive.write(working.resolve("export.zip"), projection,
                asset -> Files.newInputStream(assets.resolve(asset)));
    }
}
