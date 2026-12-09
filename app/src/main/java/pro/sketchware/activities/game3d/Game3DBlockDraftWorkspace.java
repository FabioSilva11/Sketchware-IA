package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.NativeBlock;
import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.Workspace;
import static pro.sketchware.activities.game3d.Game3DFloatingBlocksCodec.Island;

final class Game3DBlockDraftWorkspace {
    private static final int NONE = -1;
    private static final int MAX_LANE_BLOCKS = Game3DFloatingBlocksCodec.MAX_BLOCKS;
    private static final int MAX_DEPTH = 16;
    private static final Set<String> FIELDS = Set.of("version", "event", "connected", "floating");

    private Game3DBlockDraftWorkspace() {}

    static JsonObject encode(Workspace workspace, String event) {
        require(event != null && Game3DBlockCatalog.findEvent(event) != null);
        int first = workspace.eventRoots().getOrDefault(event, NONE);
        var connected = new ArrayList<NativeBlock>();
        collect(first, index(workspace), new HashSet<>(), connected, 1);
        if (!connected.isEmpty()) require(definition(connected.get(0)).result() == Game3DBlockCatalog.ResultKind.STATEMENT);
        var state = new JsonObject();
        state.addProperty("version", 1);
        state.addProperty("event", event);
        state.add("connected", first == NONE ? new JsonArray() :
                Game3DFloatingBlocksCodec.comparable(List.of(new Island(0, 0, first, connected))));
        // Keep the v1 envelope readable; loose stacks belong only to the open editor.
        state.add("floating", new JsonArray());
        return state;
    }

    static Workspace restore(JsonObject state, Workspace original, String event) {
        require(state != null && state.keySet().equals(FIELDS) && event != null
                && Game3DBlockCatalog.findEvent(event) != null);
        var version = state.get("version");
        var scope = state.get("event");
        require(version.isJsonPrimitive() && version.getAsJsonPrimitive().isNumber() && "1".equals(version.getAsString()));
        require(scope.isJsonPrimitive() && scope.getAsJsonPrimitive().isString() && event.equals(scope.getAsString()));
        require(state.get("connected").isJsonArray() && state.get("floating").isJsonArray());
        List<Island> connected = Game3DFloatingBlocksCodec.decode(state.getAsJsonArray("connected"));
        // Older builds persisted islands. Ignore their contents rather than letting them
        // resurrect loose blocks or prevent recovery of the connected event.
        require(connected.size() <= 1);
        Island island = connected.isEmpty() ? null : connected.get(0);
        var previous = index(original);
        var replacedIds = new HashSet<Integer>();
        collect(original.eventRoots().getOrDefault(event, NONE), previous, replacedIds, new ArrayList<>(), 1);
        var others = new ArrayList<>(original.blocks());
        others.removeIf(block -> replacedIds.contains(Integer.parseInt(block.id())));
        var roots = new LinkedHashMap<>(original.eventRoots());
        roots.remove(event);
        if (island != null) {
            require(island.x() == 0 && island.y() == 0);
            int offset = others.stream().mapToInt(block -> Integer.parseInt(block.id())).max().orElse(0);
            require(offset < Integer.MAX_VALUE - MAX_LANE_BLOCKS - 10);
            var mapped = new HashMap<Integer, Integer>();
            for (var block : island.blocks()) mapped.put(Integer.parseInt(block.id()), ++offset);
            require(definition(index(new Workspace(Map.of(), island.blocks())).get(island.root())).result()
                    == Game3DBlockCatalog.ResultKind.STATEMENT);
            for (var block : island.blocks()) {
                var values = new ArrayList<>(block.parameters());
                var def = definition(block);
                for (int i = 0; i < values.size(); i++) {
                    String value = values.get(i);
                    if (Game3DFloatingBlocksCodec.reporter(def.arguments().get(i), value)) {
                        values.set(i, "@" + mapped.get(Integer.parseInt(value.substring(1))));
                    }
                }
                others.add(new NativeBlock(Integer.toString(mapped.get(Integer.parseInt(block.id()))),
                        block.opCode(), block.spec(), block.type(), block.color(), values,
                        mapped.getOrDefault(block.nextBlock(), NONE), mapped.getOrDefault(block.subStack1(), NONE),
                        mapped.getOrDefault(block.subStack2(), NONE)));
            }
            roots.put(event, mapped.get(island.root()));
        }
        return new Workspace(roots, others);
    }

    private static Map<Integer, NativeBlock> index(Workspace workspace) {
        require(workspace != null && workspace.blocks().size() <= 4096);
        var indexed = new HashMap<Integer, NativeBlock>();
        for (var block : workspace.blocks()) require(indexed.put(Integer.parseInt(block.id()), block) == null);
        return indexed;
    }

    private static void collect(int first, Map<Integer, NativeBlock> indexed, Set<Integer> visited,
                                List<NativeBlock> lane, int depth) {
        while (first != NONE) {
            require(depth <= MAX_DEPTH && first > 0 && visited.add(first) && visited.size() <= MAX_LANE_BLOCKS);
            var block = indexed.get(first);
            require(block != null);
            var def = definition(block);
            require(block.parameters().size() == def.arity());
            lane.add(block);
            for (int i = 0; i < def.arity(); i++) {
                String value = block.parameters().get(i);
                if (Game3DFloatingBlocksCodec.reporter(def.arguments().get(i), value)) {
                    collect(Integer.parseInt(value.substring(1)), indexed, visited, lane, depth + 1);
                }
            }
            collect(block.subStack1(), indexed, visited, lane, depth + 1);
            collect(block.subStack2(), indexed, visited, lane, depth + 1);
            first = block.nextBlock();
        }
    }

    private static Game3DBlockCatalog.BlockDef definition(NativeBlock block) {
        require(block != null);
        var def = Game3DBlockCatalog.find("ifElse".equals(block.opCode()) ? "if" : block.opCode());
        require(def != null);
        return def;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Rascunho de blocos incompatível ou grande demais.");
    }
}
