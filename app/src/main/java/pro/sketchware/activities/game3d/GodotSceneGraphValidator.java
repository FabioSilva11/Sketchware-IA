package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import pro.sketchware.activities.game3d.GodotProjectArchive.InvalidSceneException;

/** Validates portable v4 scenes. Keep schema and bounds aligned with project/scene_graph.gd. */
final class GodotSceneGraphValidator {
    static final int VERSION = 4;
    static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_OBJECTS = 256;
    private static final long MAX_ID = Integer.MAX_VALUE;
    // Root/object/array layers add depth to the AST's maximum of 16 nested nodes.
    private static final int MAX_JSON_DEPTH = 36;
    private static final int MAX_JSON_ARRAY = 384;
    private static final Set<String> SCENE_FIELDS = Set.of("version", "next_id", "objects", "goal", "scripts");
    private static final Set<String> PROGRAM_SCENE_FIELDS =
            Set.of("version", "next_id", "objects", "goal", "scripts", "program");
    private static final Set<String> OBJECT_FIELDS = Set.of("id", "parent_id", "shape", "name", "tags",
            "active", "visible", "locked", "position", "rotation", "scale");
    private static final Set<String> MODEL_FIELDS = Set.of("id", "parent_id", "shape", "name", "tags",
            "active", "visible", "locked", "position", "rotation", "scale", "asset_id");
    private static final Set<String> SHAPES = Set.of("cube", "sphere", "cylinder", "capsule", "plane", "cone", "pyramid", "torus", "platform", "group", "model");
    private static final Set<String> DIRECTIONS = Set.of("north", "east", "south", "west");

    private GodotSceneGraphValidator() {}

    /** Validates the exact bytes an archive would store; does not mutate or retain the byte buffer. */
    static JsonObject parse(byte[] snapshot) throws InvalidSceneException {
        require(snapshot != null && snapshot.length <= MAX_BYTES);
        try (JsonReader input = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(snapshot), StandardCharsets.UTF_8.newDecoder()))) {
            input.setStrictness(Strictness.STRICT);
            JsonObject scene = object(read(input, 1));
            require(input.peek() == JsonToken.END_DOCUMENT);
            validate(scene);
            return scene;
        } catch (InvalidSceneException invalid) {
            throw invalid;
        } catch (IOException | IllegalStateException | NumberFormatException malformed) {
            throw new InvalidSceneException();
        }
    }

    /** Validate a parsed object without retaining or modifying it. Use parse for untrusted bytes. */
    static void validate(JsonObject scene) throws InvalidSceneException {
        require(scene != null && (scene.keySet().equals(SCENE_FIELDS)
                || scene.keySet().equals(PROGRAM_SCENE_FIELDS)));
        integer(scene.get("version"), VERSION, VERSION);
        long nextId = integer(scene.get("next_id"), 1, MAX_ID + 1);
        JsonArray entries = array(scene.get("objects"));
        require(entries.size() <= MAX_OBJECTS);
        Map<Long, Long> parents = new HashMap<>();
        for (JsonElement entry : entries) {
            JsonObject node = object(entry);
            String shape = string(node.get("shape"));
            boolean model = "model".equals(shape);
            require(SHAPES.contains(shape) && node.keySet().equals(model ? MODEL_FIELDS : OBJECT_FIELDS));
            if (model) require(Game3DModelAssets.isAssetId(string(node.get("asset_id"))));
            long id = integer(node.get("id"), 1, Math.min(MAX_ID, nextId - 1));
            long parent = integer(node.get("parent_id"), 0, MAX_ID);
            require(parents.put(id, parent) == null);
            label(node.get("name"), 80);
            JsonArray tags = array(node.get("tags"));
            require(tags.size() <= 16);
            Set<String> seen = new HashSet<>();
            for (JsonElement tag : tags) require(seen.add(label(tag, 32)));
            for (String flag : new String[]{"active", "visible", "locked"}) {
                require(primitive(node.get(flag)).isBoolean());
            }
            axes(node.get("position"), -1000, 1000);
            axes(node.get("rotation"), -360000, 360000);
            axes(node.get("scale"), 0.01, 100);
        }
        for (long id : parents.keySet()) {
            Set<Long> path = new HashSet<>();
            while (id != 0) {
                require(path.add(id) && parents.containsKey(id));
                id = parents.get(id);
            }
        }
        JsonElement goal = scene.get("goal");
        if (!goal.isJsonNull()) {
            JsonArray cell = array(goal);
            require(cell.size() == 3);
            integer(cell.get(0), -5, 5);
            integer(cell.get(1), 0, 0);
            integer(cell.get(2), -5, 5);
        }
        validateScripts(object(scene.get("scripts")));
        if (scene.has("program")) validateProgram(object(scene.get("program")), parents.keySet());
    }

    private static void validateProgram(JsonObject program, Set<Long> objectIds) throws InvalidSceneException {
        final Game3DBlockAstCodec.Workspace workspace;
        try {
            workspace = Game3DBlockAstCodec.decode(program);
        } catch (IllegalArgumentException invalidAst) {
            throw new InvalidSceneException();
        }
        // Decode produces only reachable beans, whose literal parameter fields are canonicalized.
        for (var block : workspace.blocks()) {
            // Native "ifElse" is a presentation alias with no object-ID fields.
            var definition = Game3DBlockCatalog.find(block.opCode());
            if (definition == null) continue;
            for (int i = 0; i < definition.arity(); i++) {
                if (definition.arguments().get(i) == Game3DBlockCatalog.ArgumentKind.OBJECT_ID) {
                    require(objectIds.contains(Long.parseLong(block.parameters().get(i))));
                }
            }
        }
    }

    private static void validateScripts(JsonObject scripts) throws InvalidSceneException {
        for (Map.Entry<String, JsonElement> event : scripts.entrySet()) {
            boolean start = "start".equals(event.getKey());
            require(start || "goal".equals(event.getKey()));
            JsonArray blocks = array(event.getValue());
            require(blocks.size() <= 12);
            for (JsonElement value : blocks) {
                JsonObject block = object(value);
                String op = string(block.get("op"));
                if ("win".equals(op)) {
                    require(start && block.size() == 1);
                } else {
                    require(block.size() == 2);
                    String arg = string(block.get("arg"));
                    require(switch (op) {
                        case "move" -> DIRECTIONS.contains(arg);
                        case "message" -> arg.codePointCount(0, arg.length()) <= 80;
                        default -> false;
                    });
                }
            }
        }
    }

    private static JsonElement read(JsonReader input, int depth) throws IOException {
        require(depth <= MAX_JSON_DEPTH);
        return switch (input.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject result = new JsonObject();
                input.beginObject();
                while (input.hasNext()) {
                    String key = input.nextName();
                    require(!result.has(key));
                    result.add(key, read(input, depth + 1));
                }
                input.endObject();
                yield result;
            }
            case BEGIN_ARRAY -> {
                JsonArray result = new JsonArray();
                input.beginArray();
                while (input.hasNext()) {
                    require(result.size() < MAX_JSON_ARRAY);
                    result.add(read(input, depth + 1));
                }
                input.endArray();
                yield result;
            }
            case BOOLEAN -> new JsonPrimitive(input.nextBoolean());
            case STRING -> new JsonPrimitive(input.nextString());
            case NUMBER -> {
                String value = input.nextString();
                // Canonical Godot coordinates need nowhere near this many characters.
                require(value.length() <= 128);
                yield new JsonPrimitive(new BigDecimal(value));
            }
            case NULL -> {
                input.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new InvalidSceneException();
        };
    }

    private static void axes(JsonElement value, double min, double max) throws InvalidSceneException {
        JsonArray vector = array(value);
        require(vector.size() == 3);
        for (JsonElement axis : vector) number(axis, min, max);
    }

    private static long integer(JsonElement value, long min, long max) throws InvalidSceneException {
        double number = number(value, min, max);
        require(number == Math.floor(number));
        return (long) number;
    }

    private static double number(JsonElement value, double min, double max) throws InvalidSceneException {
        JsonPrimitive token = primitive(value);
        require(token.isNumber());
        try {
            double number = token.getAsDouble();
            require(Double.isFinite(number) && number >= min && number <= max);
            return number;
        } catch (NumberFormatException invalid) {
            throw new InvalidSceneException();
        }
    }

    private static String label(JsonElement value, int max) throws InvalidSceneException {
        String label = string(value);
        require(!label.trim().isEmpty() && label.codePointCount(0, label.length()) <= max
                && label.codePoints().noneMatch(code -> code < 32));
        return label;
    }

    private static String string(JsonElement value) throws InvalidSceneException {
        JsonPrimitive token = primitive(value);
        require(token.isString());
        return token.getAsString();
    }

    private static JsonPrimitive primitive(JsonElement value) throws InvalidSceneException {
        require(value != null && value.isJsonPrimitive());
        return value.getAsJsonPrimitive();
    }

    private static JsonObject object(JsonElement value) throws InvalidSceneException {
        require(value != null && value.isJsonObject());
        return value.getAsJsonObject();
    }

    private static JsonArray array(JsonElement value) throws InvalidSceneException {
        require(value != null && value.isJsonArray());
        return value.getAsJsonArray();
    }

    private static void require(boolean condition) throws InvalidSceneException {
        if (!condition) throw new InvalidSceneException();
    }
}
