package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.NativeBlock;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ResultKind;

/** Authoring-only free stacks. This data is not part of a Godot program or scene graph. */
final class Game3DFloatingBlocksCodec {
    private static final int NONE = -1;
    static final int MAX_BLOCKS = 384;
    static final int MAX_DP = 16_384;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_BYTES_ESTIMATE = 120_000;
    private static final Set<String> ISLAND_FIELDS = Set.of("x", "y", "root", "blocks");
    private static final Set<String> BLOCK_FIELDS = Set.of("id", "op", "args", "next", "first", "second");

    private Game3DFloatingBlocksCodec() {}

    record Island(int x, int y, int root, List<NativeBlock> blocks) {
        Island { blocks = List.copyOf(blocks); }
    }

    static void validate(JsonArray stored) { decode(stored); }

    /** Normalize workspace IDs for change detection after rebasing on open. */
    static JsonArray comparable(List<Island> islands) {
        var normalized = new ArrayList<Island>();
        for (var island : islands) {
            Map<Integer, Integer> ids = new HashMap<>();
            for (var block : island.blocks()) ids.put(parseId(block.id()), ids.size() + 1);
            var blocks = new ArrayList<NativeBlock>();
            for (var block : island.blocks()) {
                var def = Game3DBlockCatalog.find("ifElse".equals(block.opCode()) ? "if" : block.opCode());
                List<String> values = new ArrayList<>(block.parameters());
                for (int i = 0; i < values.size(); i++) {
                    String value = values.get(i);
                    if (reporter(def.arguments().get(i), value)) {
                        values.set(i, "@" + ids.get(parseId(value.substring(1))));
                    }
                }
                blocks.add(new NativeBlock(Integer.toString(ids.get(parseId(block.id()))), block.opCode(),
                        block.spec(), block.type(), block.color(), values, ids.getOrDefault(block.nextBlock(), NONE),
                        ids.getOrDefault(block.subStack1(), NONE), ids.getOrDefault(block.subStack2(), NONE)));
            }
            normalized.add(new Island(island.x(), island.y(), ids.get(island.root()), blocks));
        }
        return encode(normalized);
    }

    static JsonArray encode(List<Island> islands) {
        JsonArray result = new JsonArray();
        int count = 0;
        for (var island : islands) {
            count += island.blocks().size();
            require(count <= MAX_BLOCKS && result.size() < MAX_BLOCKS);
            var saved = new JsonObject();
            saved.addProperty("x", island.x());
            saved.addProperty("y", island.y());
            saved.addProperty("root", island.root());
            JsonArray blocks = new JsonArray();
            for (var block : island.blocks()) {
                var node = new JsonObject();
                node.addProperty("id", parseId(block.id()));
                node.addProperty("op", block.opCode());
                var args = new JsonArray();
                for (String arg : block.parameters()) args.add(arg);
                node.add("args", args);
                node.addProperty("next", block.nextBlock());
                node.addProperty("first", block.subStack1());
                node.addProperty("second", block.subStack2());
                blocks.add(node);
            }
            saved.add("blocks", blocks);
            result.add(saved);
        }
        validate(result);
        return result;
    }

    static List<Island> decode(JsonArray stored) {
        if (stored == null) return List.of(); // pre-island authoring data
        require(stored.size() <= MAX_BLOCKS);
        var islands = new ArrayList<Island>();
        int total = 0;
        int estimatedSize = 0;
        for (JsonElement row : stored) {
            var island = object(row, ISLAND_FIELDS);
            int x = integer(island.get("x"), 0, MAX_DP);
            int y = integer(island.get("y"), 0, MAX_DP);
            int root = integer(island.get("root"), 1, Integer.MAX_VALUE);
            var blocks = array(island.get("blocks"));
            require(!blocks.isEmpty() && blocks.size() <= MAX_BLOCKS - total);
            total += blocks.size();
            var sequence = new ArrayList<NativeBlock>();
            var indexed = new HashMap<Integer, NativeBlock>();
            for (JsonElement item : blocks) {
                var raw = object(item, BLOCK_FIELDS);
                int id = integer(raw.get("id"), 1, Integer.MAX_VALUE);
                String op = string(raw.get("op"), 80);
                var def = Game3DBlockCatalog.find("ifElse".equals(op) ? "if" : op);
                require(def != null);
                JsonArray args = array(raw.get("args"));
                require(args.size() == def.arity());
                var values = new ArrayList<String>();
                for (var arg : args) {
                    String value = string(arg, Game3DBlockCatalog.MAX_CODE_SOURCE_LENGTH);
                    estimatedSize += value.length() * 6;
                    require(estimatedSize <= MAX_BYTES_ESTIMATE);
                    values.add(value);
                }
                var block = new NativeBlock(Integer.toString(id), op, def.spec(),
                        "ifElse".equals(op) ? "e" : def.nativeType(), def.color(), values,
                        link(raw.get("next")), link(raw.get("first")), link(raw.get("second")));
                require(indexed.put(id, block) == null);
                sequence.add(block);
            }
            Set<Integer> visited = new HashSet<>();
            walk(root, null, 1, visited, indexed);
            require(visited.size() == indexed.size());
            islands.add(new Island(x, y, root, sequence));
        }
        return List.copyOf(islands);
    }

    private static void walk(int id, ResultKind expected, int depth, Set<Integer> visited,
                             Map<Integer, NativeBlock> indexed) {
        while (id != NONE) {
            require(depth <= MAX_DEPTH);
            NativeBlock block = indexed.get(id);
            require(block != null && visited.add(id));
            boolean hasElse = "ifElse".equals(block.opCode());
            var def = Game3DBlockCatalog.find(hasElse ? "if" : block.opCode());
            require(expected == null || def.result() == expected);
            require(def.result() == ResultKind.STATEMENT || block.nextBlock() == NONE);
            require(def.bodyCount() > 0 || block.subStack1() == NONE);
            require(hasElse || block.subStack2() == NONE);
            walk(block.subStack1(), ResultKind.STATEMENT, depth + 1, visited, indexed);
            walk(block.subStack2(), ResultKind.STATEMENT, depth + 1, visited, indexed);
            for (int i = 0; i < def.arity(); i++) {
                String value = block.parameters().get(i);
                ArgumentKind kind = def.arguments().get(i);
                if (reporter(kind, value)) {
                    walk(parseId(value.substring(1)),
                            kind == ArgumentKind.BOOLEAN_EXPRESSION ? ResultKind.BOOLEAN : ResultKind.NUMBER,
                            depth + 1, visited, indexed);
                } else {
                    require(kind.acceptsNativeLiteral(value)
                            || (value.isEmpty() && (kind == ArgumentKind.OBJECT_ID || kind == ArgumentKind.SCENE_ID || kind == ArgumentKind.BOOLEAN_EXPRESSION || kind == ArgumentKind.CLIP_NAME)));
                }
            }
            expected = ResultKind.STATEMENT;
            id = block.nextBlock();
        }
    }

    static boolean reporter(ArgumentKind kind, String value) {
        return (kind == ArgumentKind.BOOLEAN_EXPRESSION || kind == ArgumentKind.NUMBER_EXPRESSION)
                && value.startsWith("@");
    }

    private static JsonObject object(JsonElement e, Set<String> keys) {
        require(e != null && e.isJsonObject() && e.getAsJsonObject().keySet().equals(keys));
        return e.getAsJsonObject();
    }

    private static JsonArray array(JsonElement e) {
        require(e != null && e.isJsonArray());
        return e.getAsJsonArray();
    }

    private static int link(JsonElement e) {
        int value = integer(e, NONE, Integer.MAX_VALUE);
        require(value != 0);
        return value;
    }

    private static int integer(JsonElement e, int min, int max) {
        require(e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber());
        String value = e.getAsString();
        require(value.matches("-?[0-9]{1,10}"));
        long parsed = Long.parseLong(value);
        require(parsed >= min && parsed <= max);
        return (int) parsed;
    }

    private static int parseId(String value) {
        require(value.matches("[1-9][0-9]{0,9}"));
        long parsed = Long.parseLong(value);
        require(parsed <= Integer.MAX_VALUE);
        return (int) parsed;
    }

    private static String string(JsonElement e, int max) {
        require(e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString());
        String value = e.getAsString();
        require(value.length() <= max);
        return value;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Blocos soltos inválidos ou grandes demais.");
    }
}
