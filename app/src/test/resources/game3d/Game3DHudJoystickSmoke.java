package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DHudJoystickSmoke {
    public static void main(String[] args) throws Exception {
        var doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("""
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{}}
                """).getAsJsonObject()), "blank scene");
        int id = doc.insertPositionedHud("hud_joystick", 600, 400);
        check(id == 1, "Joystick is a positioned HUD item");
        var initial = doc.snapshot();
        var expected = JsonParser.parseString("""
                {"hud_joystick":{"x":600,"y":400,"width":260,"height":240}}
                """).getAsJsonObject();
        check(doc.getObject(id).get("hud_joystick").equals(expected.get("hud_joystick")), "placement saves screen bounds");
        check(doc.insertPositionedHud("hud_joystick", 0, 0) == 0 && doc.snapshot().equals(initial), "no duplicate joystick");
        var move = expected.deepCopy();
        move.getAsJsonObject("hud_joystick").addProperty("x", 191);
        check(doc.updateObject(id, move) && doc.undo() && doc.snapshot().equals(initial) && doc.redo(), "moving is one history command");
        var moved = doc.snapshot();
        var overflow = expected.deepCopy();
        overflow.getAsJsonObject("hud_joystick").addProperty("x", 900);
        check(!doc.updateObject(id, overflow) && moved.equals(doc.snapshot()), "reject offscreen bounds atomically");
        var bad = expected.deepCopy();
        bad.getAsJsonObject("hud_joystick").addProperty("extra", "unknown");
        check(!doc.updateObject(id, bad), "reject extra key");
        var legacy = initial.deepCopy();
        legacy.getAsJsonArray("objects").get(0).getAsJsonObject().remove("hud_joystick");
        var reopened = new Game3DNativeDocument();
        check(reopened.load(legacy) && reopened.snapshot().equals(legacy), "legacy dock data not rewritten on load");
        var fallback = Game3DNativeDocument.hudLayoutForEditor(reopened.getObject(id));
        check(fallback.get("x").getAsInt() == 40 && fallback.get("y").getAsInt() == 720, "old joystick gets an editor-only dock");
        check(reopened.updateObject(id, move) && reopened.getObject(id).get("id").getAsInt() == id, "move legacy joystick without changing its id");
        int other = reopened.insertHudText(20, 20);
        check(other > 0 && !reopened.updateObject(other, move), "reject joystick config on other shapes");
        check(reopened.getProgram().size() == 0, "dropping and moving do not connect any controls");
        if (args.length == 2) {
            var authored = new Game3DNativeDocument();
            check(authored.load(moved), "load new layout");
            var collection = new Game3DSceneCollection();
            check(collection.fromSingle("Joystick", authored), "collect with HUD widget");
            Path output = Path.of(args[0]);
            Path vault = Files.createTempDirectory(output, "joy-vault");
            GodotSceneCollectionArchive.write(output.resolve("hud-joystick.zip"), collection,
                    name -> Files.newInputStream(Path.of(args[1]).resolve(name)), vault, vault);
        }
        System.out.println("PASS: Joystick native bounds, singleton, reversible move, strict schema, and legacy compatibility.");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
