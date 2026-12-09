package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;

import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.NativeBlock;
import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.Workspace;
import static pro.sketchware.activities.game3d.Game3DFloatingBlocksCodec.Island;

public final class Game3DBlockDraftWorkspaceSmoke {
    private static final int NONE = -1;

    public static void main(String[] args) {
        var originalCanonical = JsonParser.parseString("""
                {"start":[{"op":"set_var","args":["keep",{"op":"number","args":[9]}]}],
                 "update":[{"op":"set_xyz","args":[2,{"op":"number","args":[1]},{"op":"number","args":[0]},{"op":"number","args":[0]}]}]}
                """).getAsJsonObject();
        Workspace original = Game3DBlockAstCodec.decode(originalCanonical);
        var editor = new Workspace(Map.of("update", 21, "start", 25), List.of(
                block(21, "if", List.of(""), 22, NONE),
                block(22, "move_xyz", List.of("", "@23", "0", "0"), NONE, NONE),
                block(23, "absolute", List.of("-2.5"), NONE, NONE),
                block(25, "set_var", List.of("not_current", "4921"), NONE, NONE),
                block(26, "get_y", List.of(""), NONE, NONE)));
        var parked = Game3DFloatingBlocksCodec.encode(List.of(
                new Island(44, 112, 23, List.of(block(23, "get_y", List.of(""), NONE, NONE))),
                new Island(12, 18, 40, List.of(
                        block(40, "move_xyz", List.of("2", "@41", "0", "0"), 42, NONE),
                        block(41, "number", List.of("6"), NONE, NONE),
                        block(42, "set_var", List.of("loose", "3"), NONE, NONE)))));

        var payload = Game3DBlockDraftWorkspace.encode(editor, "update");
        check(!payload.toString().contains("not_current") && !payload.toString().contains("4921"),
                "no checkpoint data for other events");
        check(payload.getAsJsonArray("floating").isEmpty(), "loose reporters must never be written to disk");
        var legacy = payload.deepCopy();
        legacy.add("floating", parked);
        var recovered = Game3DBlockDraftWorkspace.restore(legacy, original, "update");
        check(Game3DBlockDraftWorkspace.encode(recovered, "update").equals(payload),
                "attach-only recovery discards detached reporter and detached stack");
        check(recovered.blocks().size() == 5 && recovered.blocks().stream().noneMatch(block ->
                        block.opCode().equals("get_y") || block.parameters().contains("loose")),
                "old sidecar cannot resurrect any disconnected node");
        legacy.getAsJsonArray("floating").add("bad legacy island");
        check(Game3DBlockDraftWorkspace.encode(Game3DBlockDraftWorkspace.restore(legacy, original, "update"), "update")
                        .equals(payload), "malformed discarded island cannot invalidate a connected draft");
        check(recovered.blocks().stream().anyMatch(block -> block.opCode().equals("set_var")
                && block.parameters().get(0).equals("keep")), "other lanes come from canonical source only");
        check(recovered.blocks().stream().noneMatch(block -> block.parameters().contains("not_current")),
                "checkpoint never overrides another event");
        check(recovered.blocks().stream().map(NativeBlock::id).distinct().count()
                == recovered.blocks().size(), "restored node IDs do not collide");
        reject(() -> Game3DBlockAstCodec.encode(recovered), "incomplete checkpoint remains non-executable");
        check(Game3DBlockAstCodec.encode(original).equals(originalCanonical), "original runtime program stays unchanged");
        var bad = payload.deepCopy();
        bad.addProperty("version", 99);
        reject(() -> Game3DBlockDraftWorkspace.restore(bad, original, "update"), "reject unknown workspace format");
        var reporter = Game3DBlockDraftWorkspace.encode(new Workspace(Map.of(), List.of()), "update");
        reporter.add("connected", Game3DFloatingBlocksCodec.encode(List.of(
                new Island(0, 0, 23, List.of(block(23, "get_y", List.of(""), NONE, NONE))))));
        reject(() -> Game3DBlockDraftWorkspace.restore(reporter, original, "update"), "reject reporter as root of event");
        var detached = Game3DBlockDraftWorkspace.encode(new Workspace(Map.of(), List.of(
                block(30, "move_xyz", List.of("2", "1", "0", "0"), NONE, NONE))), "update");
        check(detached.getAsJsonArray("connected").isEmpty(), "detached event lane must not be saved");
        check(!Game3DBlockDraftWorkspace.restore(detached, original, "update").eventRoots().containsKey("update"),
                "detached previously saved event lane must not reappear on reopen");
        System.out.println("PASS: recovery retains attached blocks only, including nested reporters; legacy loose stacks are ignored");
    }

    private static NativeBlock block(int id, String op, List<String> args, int next, int body) {
        var def = Game3DBlockCatalog.find(op);
        return new NativeBlock(Integer.toString(id), op, def.spec(), def.nativeType(), def.color(), args, next, body, NONE);
    }

    private static void reject(Runnable invoke, String message) {
        try { invoke.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(message);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
