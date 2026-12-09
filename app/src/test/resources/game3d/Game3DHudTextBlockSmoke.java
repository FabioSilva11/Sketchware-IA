package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DHudTextBlockSmoke {
    public static void main(String[] args) throws Exception {
        var definition = Game3DBlockCatalog.find("set_hud_text");
        check(definition != null && definition.matchesNativeSpec(), "registered native Texto HUD statement");
        var literal = definition.arguments().get(1);
        check(literal.acceptsNativeLiteral("Fase 2") && literal.acceptsNativeLiteral("")
                && !literal.acceptsNativeLiteral("a\nb") && !literal.acceptsNativeLiteral("x".repeat(81))
                && !literal.acceptsNativeLiteral("\uD800"), "bounded single-line UTF-8 literal");
        var ast = JsonParser.parseString("""
                {"button_press":[{"op":"set_hud_text","args":[1,"Fase 2"]}]}
                """).getAsJsonObject();
        check(ast.equals(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(ast))), "round-trip literal and ID");
        var doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("{\"version\":4,\"next_id\":1,\"objects\":[],\"goal\":null,\"scripts\":{}}").getAsJsonObject()), "start from a blank scene");
        check(doc.insert("hud_text", 0, 0, 0) == 1 && doc.insert("cube", 0, 0, 0) == 2, "valid fixture");
        check(doc.setProgram(ast), "typed HUD target");
        ast.getAsJsonArray("button_press").get(0).getAsJsonObject().getAsJsonArray("args")
                .set(0, new com.google.gson.JsonPrimitive(2));
        check(!doc.setProgram(ast), "cannot target world geometry");
        if (args.length == 2) {
            check(doc.insert("hud_button", 0, 0, 0) == 3, "author an explicit button");
            check(doc.insert("hud_text", 0, 0, 0) == 4, "author a distinct untargeted label");
            var collection = new Game3DSceneCollection();
            check(collection.fromSingle("HUD em jogo", doc), "collect the scene");
            Path out = Path.of(args[0]), assets = Path.of(args[1]);
            Path vault = Files.createTempDirectory(out, "hud-program-assets");
            GodotSceneCollectionArchive.write(out.resolve("hud-event.zip"), collection,
                    name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        }
        System.out.println("PASS: native HUD statement, round trip, literal validation, typed target and optional archive export.");
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
