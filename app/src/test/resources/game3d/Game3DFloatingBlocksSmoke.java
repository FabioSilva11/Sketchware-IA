package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;

public final class Game3DFloatingBlocksSmoke {
    private static final int NONE = -1;

    public static void main(String[] args) {
        // A partially authored movement nested inside a condition is valid in an island.
        var floating = List.of(
                new Game3DFloatingBlocksCodec.Island(25, 250, 4, List.of(
                        block(4, "if", List.of("@5"), NONE, 6),
                        block(5, "boolean", List.of("true"), NONE, NONE),
                        block(6, "move_xyz", List.of("", "@7", "0", "0"), NONE, NONE),
                        block(7, "get_var", List.of("velocidade"), NONE, NONE))),
                new Game3DFloatingBlocksCodec.Island(2, 10, 4, List.of(
                        block(4, "set_hud_text", List.of("", "@5"), NONE, NONE))));
        var canonical = Game3DFloatingBlocksCodec.encode(floating);
        var restored = Game3DFloatingBlocksCodec.decode(canonical);
        expect(restored.equals(floating), "draft topology, literals and position roundtrip");
        expect(Game3DFloatingBlocksCodec.encode(restored).equals(canonical), "stable authoring encoding");
        expect(Game3DFloatingBlocksCodec.decode(null).isEmpty(), "old project has no islands");
        var rebased = List.of(new Game3DFloatingBlocksCodec.Island(2, 10, 18, List.of(
                block(18, "set_hud_text", List.of("", "@5"), NONE, NONE))));
        expect(Game3DFloatingBlocksCodec.comparable(rebased)
                .equals(Game3DFloatingBlocksCodec.comparable(List.of(floating.get(1)))),
                "renumbering a free stack is not a change, text @5 remains literal");
        expect(Game3DBlockAstCodec.encode(new Game3DBlockAstCodec.Workspace(Map.of(), restored.get(0).blocks())).equals(new JsonObject()),
                "free executable-looking blocks cannot enter AST without an event root");
        var reporterOnly = List.of(new Game3DFloatingBlocksCodec.Island(7, 9, 2,
                List.of(block(2, "get_x", List.of(""), NONE, NONE))));
        expect(Game3DFloatingBlocksCodec.decode(Game3DFloatingBlocksCodec.encode(reporterOnly)).equals(reporterOnly),
                "reporter blocks can be independently parked before choosing an object");
        reject(() -> Game3DFloatingBlocksCodec.encode(List.of(
                new Game3DFloatingBlocksCodec.Island(1, 2, 1,
                        List.of(block(1, "add", List.of("@2", "0"), NONE, NONE))),
                new Game3DFloatingBlocksCodec.Island(3, 4, 2,
                        List.of(block(2, "number", List.of("7"), NONE, NONE))))),
                "an island cannot reference another island");
        var draftSwitches = List.of(new Game3DFloatingBlocksCodec.Island(8, 8, 4, List.of(
                block(4, "switch_scene", List.of(""), 5, NONE),
                block(5, "switch_scene", List.of("123"), NONE, NONE))));
        expect(Game3DFloatingBlocksCodec.decode(Game3DFloatingBlocksCodec.encode(draftSwitches)).equals(draftSwitches),
                "detached scene blocks retain blank and numeric choice");
        expect(Game3DBlockAstCodec.sceneTargetIds(Game3DBlockAstCodec.encode(
                new Game3DBlockAstCodec.Workspace(Map.of(), draftSwitches.get(0).blocks()))).isEmpty(),
                "detached scene blocks create no collection dependency");
        reject(() -> Game3DFloatingBlocksCodec.encode(List.of(
                new Game3DFloatingBlocksCodec.Island(3, 3, 1, List.of(block(1, "switch_scene", List.of("@2"), NONE, NONE))))),
                "scene choice is not a reporter socket");
        var oldProgram = com.google.gson.JsonParser.parseString(
                "{\"start\":[{\"op\":\"set_var\",\"args\":[\"x\",{\"op\":\"number\",\"args\":[2]}]}],\"update\":[]}").getAsJsonObject();
        var editedProgram = oldProgram.deepCopy();
        editedProgram.add("button_press", new com.google.gson.JsonArray());
        editedProgram.remove("update");
        var eventEdit = Game3DBlockAstCodec.patchEvent(oldProgram, Game3DBlockAstCodec.decode(oldProgram), editedProgram, "update");
        expect(eventEdit.get("start").toString().equals(oldProgram.get("start").toString())
                && !eventEdit.has("button_press") && !eventEdit.has("update"), "current event patch leaves other lanes byte-equivalent");
        var bad = canonical.deepCopy();
        bad.get(0).getAsJsonObject().addProperty("x", -1);
        reject(() -> Game3DFloatingBlocksCodec.validate(bad), "reject negative coordinate");
        reject(() -> Game3DFloatingBlocksCodec.encode(List.of(new Game3DFloatingBlocksCodec.Island(1, 2, 1,
                List.of(block(1, "repeat", List.of("2"), 1, NONE))))), "reject cycle");
        reject(() -> Game3DFloatingBlocksCodec.encode(List.of(new Game3DFloatingBlocksCodec.Island(1, 2, 1,
                List.of(block(1, "move_xyz", List.of("", "@2", "0", "0"), NONE, NONE),
                        block(2, "boolean", List.of("true"), NONE, NONE))))), "reject incompatible reporter");
        reject(() -> Game3DFloatingBlocksCodec.encode(List.of(new Game3DFloatingBlocksCodec.Island(1, 2, 1,
                List.of(block(1, "repeat", List.of("3"), NONE, NONE),
                        block(2, "repeat", List.of("3"), NONE, NONE))))), "reject unowned block");
        System.out.println("Game3DFloatingBlocksSmoke: authoring roundtrip, runtime exclusion and malformed workspace verified");
    }

    private static Game3DBlockAstCodec.NativeBlock block(int id, String op, List<String> args, int next, int body) {
        var def = Game3DBlockCatalog.find(op);
        return new Game3DBlockAstCodec.NativeBlock(Integer.toString(id), op, def.spec(), def.nativeType(),
                def.color(), args, next, body, NONE);
    }

    private static void expect(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }

    private static void reject(Runnable action, String description) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(description);
    }
}
