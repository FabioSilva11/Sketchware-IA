package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Translates a small textual language to the same typed AST used by visual blocks. */
final class GameSource3d {
    static final List<String> EVENTS = Game3DBlockCatalog.events().stream()
            .map(Game3DBlockCatalog.EventDef::id).toList();
    static final int MAX_SOURCE_LENGTH = Game3DBlockCatalog.MAX_CODE_SOURCE_LENGTH;
    private static final int MAX_STATEMENTS = 96;
    private static final Pattern LINE = Pattern.compile("(set_position|move)\\s*\\(([^()]*)\\)\\s*;");
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");

    private GameSource3d() {}

    static JsonObject compose(JsonObject document, String event, String source) {
        if (!EVENTS.contains(event)) throw new IllegalArgumentException("Evento 3D desconhecido.");
        var next = document.deepCopy();
        var program = next.has("program") ? next.getAsJsonObject("program") : new JsonObject();
        var output = program.has(event) ? program.getAsJsonArray(event) : new JsonArray();
        for (JsonElement statement : compile(source, worldObjectIds(document))) output.add(statement);
        if (!output.isEmpty()) {
            program.add(event, output);
            Game3DBlockAstCodec.decode(program);
            next.add("program", program);
        }
        return next;
    }

    /** Produces only typed operations with actual scene IDs and bounded numeric values. */
    static JsonArray compile(String source, Set<Integer> ids) {
        checkSource(source);
        var output = new JsonArray();
        int count = 0;
        String[] lines = source.split("\\r\\n|\\r|\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String sourceLine = lines[i];
            int comment = sourceLine.indexOf("//");
            if (comment >= 0) sourceLine = sourceLine.substring(0, comment);
            var text = sourceLine.trim();
            if (text.isEmpty()) continue;
            if (++count > MAX_STATEMENTS) throw error(i, "muitos comandos neste evento.");
            var command = LINE.matcher(text);
            if (!command.matches()) throw error(i, "use set_position(id, x, y, z); ou move(id, x, y, z);");
            var fields = command.group(2).split(",", -1);
            if (fields.length != 4) throw error(i, "informe o ID e as coordenadas X, Y e Z.");
            String target = fields[0].trim();
            if (!Game3DBlockCatalog.ArgumentKind.OBJECT_ID.acceptsNativeLiteral(target)) {
                throw error(i, "ID de objeto inválido.");
            }
            int id = Integer.parseInt(target);
            if (!ids.contains(id)) throw error(i, "o objeto #" + id + " não é um alvo de movimento nesta cena.");
            boolean relative = command.group(1).equals("move");
            double limit = relative ? 2_000 : 1_000;
            var arguments = new JsonArray();
            arguments.add(id);
            for (int axis = 1; axis <= 3; axis++) {
                String token = fields[axis].trim();
                if (token.length() > 32 || !NUMBER.matcher(token).matches()) {
                    throw error(i, "coordenada inválida: use números.");
                }
                double number = Double.parseDouble(token);
                if (!Double.isFinite(number) || Math.abs(number) > limit) {
                    throw error(i, "coordenada fora do limite de " + (int) limit + ".");
                }
                var numeric = new JsonArray();
                numeric.add(number);
                arguments.add(node("number", numeric));
            }
            output.add(node(relative ? "move_xyz" : "set_xyz", arguments));
        }
        return output;
    }

    static JsonObject lower(JsonObject document) {
        if (!Game3DBlockAstCodec.hasAuthoringBlock(document)) return document;
        var next = document.deepCopy();
        Set<Integer> ids = worldObjectIds(document);
        var program = next.getAsJsonObject("program");
        for (String event : EVENTS) {
            if (!program.has(event)) continue;
            try {
                program.add(event, lowerSequence(program.getAsJsonArray(event), ids));
            } catch (IllegalArgumentException invalid) {
                String label = Game3DBlockCatalog.findEvent(event).title();
                throw new IllegalArgumentException(label + " / Add Source: " + invalid.getMessage(), invalid);
            }
        }
        // Expanded branches still obey the runtime node, nesting and declaration limits.
        Game3DBlockAstCodec.decode(program);
        return next;
    }

    private static JsonArray lowerSequence(JsonArray sequence, Set<Integer> ids) {
        var lowered = new JsonArray();
        for (JsonElement entry : sequence) {
            JsonObject statement = entry.getAsJsonObject();
            if ("add_source".equals(statement.get("op").getAsString())) {
                for (JsonElement compiled : compile(statement.getAsJsonArray("args").get(0).getAsString(), ids)) {
                    lowered.add(compiled);
                }
            } else {
                for (String branch : new String[]{"body", "else"}) {
                    if (statement.has(branch)) statement.add(branch, lowerSequence(statement.getAsJsonArray(branch), ids));
                }
                lowered.add(statement);
            }
        }
        return lowered;
    }

    private static Set<Integer> worldObjectIds(JsonObject document) {
        var ids = new HashSet<Integer>();
        for (var item : document.getAsJsonArray("objects")) {
            var object = item.getAsJsonObject();
            if (Game3DBlockCatalog.acceptsObjectShape("move_xyz", object.get("shape").getAsString())) {
                ids.add(object.get("id").getAsInt());
            }
        }
        return ids;
    }

    static void checkSource(String source) {
        if (source == null || source.length() > MAX_SOURCE_LENGTH) {
            throw new IllegalArgumentException("Código muito longo para este evento.");
        }
        if (source.codePoints().anyMatch(cp -> cp >= 0xd800 && cp <= 0xdfff)) {
            throw new IllegalArgumentException("O código contém um caractere inválido.");
        }
    }

    private static JsonObject node(String operation, JsonArray arguments) {
        var node = new JsonObject();
        node.addProperty("op", operation);
        node.add("args", arguments);
        return node;
    }

    private static IllegalArgumentException error(int index, String message) {
        return new IllegalArgumentException("Linha " + (index + 1) + ": " + message);
    }
}
