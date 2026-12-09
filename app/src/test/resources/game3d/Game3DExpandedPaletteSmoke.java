package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DExpandedPaletteSmoke {
    public static void main(String[] args) throws Exception {
        var scene = new Game3DNativeDocument();
        int ramp = scene.insert("ramp", 4, 0, 4);
        int prism = scene.insert("triangular_prism", 2, 0, 4);
        int dome = scene.insert("hemisphere", -4, 0, 4);
        int group = scene.insert("group", -2, 0, 4);
        check(ramp > 0 && prism > 0 && dome > 0 && group > 0, "typed native inserts");
        var ast = JsonParser.parseString("""
                {"start":[{"op":"if","args":[{"op":"and","args":[
                  {"op":"greater_than","args":[{"op":"number","args":[2]},{"op":"number","args":[1]}]},
                  {"op":"not","args":[{"op":"equal","args":[{"op":"number","args":[0]},{"op":"number","args":[1]}]}]}
                ]}],"body":[{"op":"set_xyz","args":[%d,
                    {"op":"subtract","args":[{"op":"number","args":[4]},{"op":"number","args":[1]}]},
                    {"op":"multiply","args":[{"op":"number","args":[0.5]},{"op":"number","args":[2]}]},
                    {"op":"divide","args":[{"op":"number","args":[6]},{"op":"number","args":[3]}]}
                ]}]}]}
                """.formatted(ramp)).getAsJsonObject();
        var nativeBlocks = Game3DBlockAstCodec.decode(ast);
        check(ast.equals(Game3DBlockAstCodec.encode(nativeBlocks)), "native reporters retain socket types");
        check(scene.setProgram(ast), "saved program is valid");
        var reopened = new Game3DNativeDocument();
        check(reopened.load(scene.snapshot()) && reopened.getObject(ramp).get("shape").getAsString().equals("ramp"),
                "document reopens");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Paleta expandida", reopened), "scene collection valid");
        var output = Path.of(args[0]).resolve("palette.zip");
        var assets = Path.of(args[1]);
        GodotSceneCollectionArchive.write(output, collection, name -> Files.newInputStream(assets.resolve(name)),
                output.getParent(), output.getParent());
        Files.writeString(output.getParent().resolve("ramp-id.txt"), Integer.toString(ramp));
        System.out.println("PASS: scoped native palette, typed AST save/reopen and actual Godot ZIP.");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
