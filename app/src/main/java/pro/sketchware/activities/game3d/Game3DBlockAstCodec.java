package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.BlockDef;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ResultKind;

/** Converts the event-connected native block workspace to and from the Godot 3D AST. */
public final class Game3DBlockAstCodec {
    private static final int NONE = -1;
    private static final int MAX_NODES = 384;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_WORKSPACE_BLOCKS = 4096;
    private static final int MAX_AUTHORED_SOURCE = 32_768;
    // BlockView uses this existing presentation alias to label the second stack.
    private static final String NATIVE_IF_ELSE = "ifElse";
    private static final Set<String> LEAF_KEYS = Set.of("op", "args");
    private static final Set<String> BODY_KEYS = Set.of("op", "args", "body");
    private static final Set<String> ELSE_KEYS = Set.of("op", "args", "body", "else");

    private Game3DBlockAstCodec() {}

    /**
     * Detached BlockBean fields. Copy them by name in either direction; use an empty typeName
     * for decoded beans. Native x/y coordinates and unattached stacks are not part of the AST.
     */
    public record NativeBlock(String id, String opCode, String spec, String type, int color,
                              List<String> parameters, int nextBlock, int subStack1, int subStack2) {
        public NativeBlock {
            parameters = List.copyOf(parameters);
        }
    }

    /** Each event points to its root's first statement (not to the native event-hat block). */
    public record Workspace(Map<String, Integer> eventRoots, List<NativeBlock> blocks) {
        public Workspace {
            eventRoots = Map.copyOf(eventRoots);
            blocks = List.copyOf(blocks);
        }
    }

    public static JsonObject encode(Workspace workspace) {
        require(workspace != null && workspace.blocks().size() <= MAX_WORKSPACE_BLOCKS,
                "Área de blocos inválida ou grande demais.");
        Map<Integer, NativeBlock> indexed = new HashMap<>();
        for (NativeBlock bean : workspace.blocks()) {
            int id = nativeId(bean.id());
            require(indexed.put(id, bean) == null, "ID de bloco duplicado.");
        }
        Encoder encoder = new Encoder(indexed);
        JsonObject result = new JsonObject();
        for (var event : Game3DBlockCatalog.events()) {
            Integer root = workspace.eventRoots().get(event.id());
            if (root != null) {
                encoder.event = event.id();
                result.add(event.id(), encoder.chain(root, 1));
            }
        }
        require(result.size() == workspace.eventRoots().size(), "Evento 3D desconhecido.");
        require(encoder.variables.containsAll(encoder.reads), "Variável de bloco não declarada.");
        return result;
    }

    public static Workspace decode(JsonObject program) {
        require(program != null && program.size() <= Game3DBlockCatalog.events().size(),
                "Programa 3D inválido.");
        Decoder decoder = new Decoder();
        Map<String, Integer> roots = new HashMap<>();
        for (var event : Game3DBlockCatalog.events()) {
            if (program.has(event.id())) {
                roots.put(event.id(), decoder.chain(array(program.get(event.id())), 1));
            }
        }
        require(roots.size() == program.size(), "Evento 3D desconhecido.");
        Workspace result = new Workspace(roots, decoder.blocks);
        // Check cross-event declarations and native ownership after conversion.
        encode(result);
        return result;
    }

    /** Collection-level targets in executable blocks only, including nested stacks. */
    public static Set<Integer> sceneTargetIds(JsonObject program) {
        Set<Integer> targets = new HashSet<>();
        for (NativeBlock block : decode(program).blocks()) {
            var def = Game3DBlockCatalog.find(block.opCode());
            if (def == null) continue;
            for (int i = 0; i < def.arity(); i++) {
                if (def.arguments().get(i) == ArgumentKind.SCENE_ID) {
                    targets.add(Integer.parseInt(block.parameters().get(i)));
                }
            }
        }
        return Set.copyOf(targets);
    }

    /**
     * Preserve unrelated event representations; the editor has already encoded
     * and structurally validated the connected graph as a whole.
     */
    static JsonObject patchEvent(JsonObject originalProgram, Workspace original, JsonObject encoded, String event) {
        require(Game3DBlockCatalog.findEvent(event) != null, "Evento 3D desconhecido.");
        var result = originalProgram.deepCopy();
        var updated = encoded.get(event);
        if (!java.util.Objects.equals(encode(original).get(event), updated)) {
            if (updated == null) result.remove(event);
            else result.add(event, updated.deepCopy());
        }
        return result;
    }

    private static final class Encoder {
        final Map<Integer, NativeBlock> beans;
        final Set<Integer> used = new HashSet<>();
        final Set<String> variables = new HashSet<>();
        final Set<String> reads = new HashSet<>();
        int count;
        int sourceLength;
        String event;

        Encoder(Map<Integer, NativeBlock> beans) { this.beans = beans; }

        JsonArray chain(int id, int depth) {
            JsonArray sequence = new JsonArray();
            while (id != NONE) {
                NativeBlock block = take(id, depth);
                sequence.add(node(block, ResultKind.STATEMENT, depth));
                id = block.nextBlock();
            }
            return sequence;
        }

        NativeBlock take(int id, int depth) {
            NativeBlock bean = beans.get(id);
            require(bean != null && used.add(id), "Bloco ausente, cíclico ou encaixado mais de uma vez.");
            count(depth);
            return bean;
        }

        void count(int depth) {
            require(depth <= MAX_DEPTH && ++count <= MAX_NODES, "Limite de tamanho ou encaixes excedido.");
        }

        JsonObject node(NativeBlock block, ResultKind expected, int depth) {
            boolean hasElse = NATIVE_IF_ELSE.equals(block.opCode());
            BlockDef def = definition(hasElse ? "if" : block.opCode(), expected);
            require(!"switch_scene".equals(def.op()) || Game3DBlockCatalog.allowsSceneSwitch(event),
                    "Troque de cena em um evento de botão ou gatilho.");
            require((hasElse ? "e" : def.nativeType()).equals(block.type()), "Forma nativa incompatível com o bloco.");
            require(block.parameters().size() == def.arity(), "Quantidade de argumentos inválida.");
            require(expected == ResultKind.STATEMENT || block.nextBlock() == NONE,
                    "Valor encaixado não pode encadear comandos.");
            require(def.bodyCount() != 0 || block.subStack1() == NONE, "Corpo inesperado.");
            require(hasElse || block.subStack2() == NONE, "Ramo senão inesperado.");
            JsonObject result = new JsonObject();
            result.addProperty("op", def.op());
            JsonArray args = new JsonArray();
            for (int i = 0; i < def.arity(); i++) {
                args.add(argument(def.arguments().get(i), block.parameters().get(i), depth));
            }
            if ("set_var".equals(def.op())) variables.add(args.get(0).getAsString());
            if ("get_var".equals(def.op())) reads.add(args.get(0).getAsString());
            result.add("args", args);
            checkRepeat(def, args);
            if (def.bodyCount() != 0) result.add("body", chain(block.subStack1(), depth + 1));
            if (hasElse) result.add("else", chain(block.subStack2(), depth + 1));
            return result;
        }

        JsonElement argument(ArgumentKind kind, String value, int depth) {
            if (kind == ArgumentKind.NUMBER_EXPRESSION || kind == ArgumentKind.BOOLEAN_EXPRESSION) {
                ResultKind expected = kind == ArgumentKind.NUMBER_EXPRESSION ? ResultKind.NUMBER : ResultKind.BOOLEAN;
                if (value.startsWith("@")) {
                    return node(take(nativeId(value.substring(1)), depth + 1), expected, depth + 1);
                }
                require(kind.acceptsNativeLiteral(value), "Entrada não contém o valor esperado.");
                count(depth + 1);
                JsonObject literal = new JsonObject();
                literal.addProperty("op", "number");
                JsonArray args = new JsonArray();
                args.add(Double.parseDouble(value));
                literal.add("args", args);
                return literal;
            }
            require(kind.acceptsNativeLiteral(value), "Argumento de bloco inválido.");
            return switch (kind) {
                case OBJECT_ID, SCENE_ID -> new JsonPrimitive(nativeId(value));
                case NUMBER_LITERAL -> new JsonPrimitive(Double.parseDouble(value));
                case BOOLEAN_LITERAL -> new JsonPrimitive(Boolean.parseBoolean(value));
                case VARIABLE_NAME, HUD_TEXT_LITERAL, CLIP_NAME -> new JsonPrimitive(value);
                case CODE_SOURCE -> {
                    sourceLength += value.length();
                    require(sourceLength <= MAX_AUTHORED_SOURCE, "Código demais nos blocos desta cena.");
                    yield new JsonPrimitive(value);
                }
                default -> throw invalid("Tipo de argumento desconhecido.");
            };
        }
    }

    private static final class Decoder {
        final List<NativeBlock> blocks = new ArrayList<>();
        final Set<JsonObject> used = Collections.newSetFromMap(new IdentityHashMap<>());
        int count;

        int chain(JsonArray sequence, int depth) {
            require(sequence.size() <= MAX_NODES, "Sequência de blocos grande demais.");
            int next = NONE;
            // Reverse emission preserves native nextBlock ordering without recursion on siblings.
            for (int i = sequence.size() - 1; i >= 0; i--) {
                next = node(object(sequence.get(i)), ResultKind.STATEMENT, depth, next);
            }
            return next;
        }

        int node(JsonObject ast, ResultKind expected, int depth, int next) {
            require(depth <= MAX_DEPTH && ++count <= MAX_NODES, "Limite de tamanho ou encaixes excedido.");
            require(used.add(ast), "Nó do programa reutilizado ou cíclico.");
            int id = count;
            BlockDef def = definition(string(ast.get("op")), expected);
            boolean hasElse = "if".equals(def.op()) && ast.has("else");
            Set<String> keys = hasElse ? ELSE_KEYS : def.bodyCount() == 0 ? LEAF_KEYS : BODY_KEYS;
            require(ast.keySet().equals(keys), "Estrutura do bloco inválida.");
            JsonArray args = array(ast.get("args"));
            require(args.size() == def.arity(), "Quantidade de argumentos inválida.");
            List<String> parameters = new ArrayList<>();
            for (int i = 0; i < def.arity(); i++) {
                parameters.add(argument(def.arguments().get(i), args.get(i), depth + 1));
            }
            checkRepeat(def, args);
            int first = def.bodyCount() == 0 ? NONE : chain(array(ast.get("body")), depth + 1);
            int second = hasElse ? chain(array(ast.get("else")), depth + 1) : NONE;
            blocks.add(new NativeBlock(Integer.toString(id), hasElse ? NATIVE_IF_ELSE : def.op(), def.spec(),
                    hasElse ? "e" : def.nativeType(),
                    def.color(), parameters, next, first, second));
            return id;
        }

        String argument(ArgumentKind kind, JsonElement value, int depth) {
            return switch (kind) {
                case NUMBER_EXPRESSION -> "@" + node(object(value), ResultKind.NUMBER, depth, NONE);
                case BOOLEAN_EXPRESSION -> "@" + node(object(value), ResultKind.BOOLEAN, depth, NONE);
                case NUMBER_LITERAL -> Double.toString(number(value, 1_000_000));
                case BOOLEAN_LITERAL -> {
                    JsonPrimitive token = primitive(value);
                    require(token.isBoolean(), "Valor lógico inválido.");
                    yield Boolean.toString(token.getAsBoolean());
                }
                case OBJECT_ID, SCENE_ID -> {
                    double id = number(value, Integer.MAX_VALUE);
                    require(id >= 1 && id == Math.floor(id),
                            kind == ArgumentKind.SCENE_ID ? "ID de cena inválido." : "ID de objeto inválido.");
                    yield Integer.toString((int) id);
                }
                case CODE_SOURCE -> {
                    String code = string(value);
                    require(kind.acceptsNativeLiteral(code), "Código de bloco inválido ou muito longo.");
                    yield code;
                }
                case HUD_TEXT_LITERAL -> {
                    String text = string(value);
                    require(kind.acceptsNativeLiteral(text), "Use até 80 caracteres em uma linha.");
                    yield text;
                }
                case CLIP_NAME -> {
                    String clip = string(value);
                    require(kind.acceptsNativeLiteral(clip), "Escolha o nome de um clipe do GLB.");
                    yield clip;
                }
                case VARIABLE_NAME -> {
                    String name = string(value);
                    require(kind.acceptsNativeLiteral(name), "Nome de variável inválido.");
                    yield name;
                }
            };
        }
    }

    static boolean hasAuthoringBlock(JsonObject document) {
        if (!document.has("program")) return false;
        for (var event : document.getAsJsonObject("program").entrySet()) {
            if (containsSource(event.getValue().getAsJsonArray())) return true;
        }
        return false;
    }

    private static boolean containsSource(JsonArray sequence) {
        for (JsonElement entry : sequence) {
            JsonObject statement = entry.getAsJsonObject();
            if ("add_source".equals(statement.get("op").getAsString())) return true;
            if (statement.has("body") && containsSource(statement.getAsJsonArray("body"))) return true;
            if (statement.has("else") && containsSource(statement.getAsJsonArray("else"))) return true;
        }
        return false;
    }

    private static void checkRepeat(BlockDef def, JsonArray args) {
        if (!"repeat".equals(def.op())) return;
        JsonObject expression = args.get(0).getAsJsonObject();
        if (!"number".equals(expression.get("op").getAsString())) return;
        double repeats = expression.getAsJsonArray("args").get(0).getAsDouble();
        require(repeats >= 0 && repeats <= 128 && repeats == Math.floor(repeats),
                "Número de repetições deve ser inteiro entre 0 e 128.");
    }

    private static BlockDef definition(String op, ResultKind expected) {
        BlockDef def = Game3DBlockCatalog.find(op);
        require(def != null && def.result() == expected, "Bloco desconhecido ou de tipo incompatível.");
        return def;
    }

    private static int nativeId(String text) {
        require(ArgumentKind.OBJECT_ID.acceptsNativeLiteral(text), "Identificador inválido.");
        return Integer.parseInt(text);
    }

    private static JsonObject object(JsonElement value) {
        require(value != null && value.isJsonObject(), "Bloco precisa ser um objeto.");
        return value.getAsJsonObject();
    }

    private static JsonArray array(JsonElement value) {
        require(value != null && value.isJsonArray(), "Esperada lista de blocos ou argumentos.");
        return value.getAsJsonArray();
    }

    private static JsonPrimitive primitive(JsonElement value) {
        require(value != null && value.isJsonPrimitive(), "Esperado argumento literal.");
        return value.getAsJsonPrimitive();
    }

    private static String string(JsonElement value) {
        JsonPrimitive token = primitive(value);
        require(token.isString(), "Esperado argumento de texto.");
        return token.getAsString();
    }

    private static double number(JsonElement value, double max) {
        JsonPrimitive token = primitive(value);
        require(token.isNumber(), "Esperado argumento numérico.");
        double number = token.getAsDouble();
        require(Double.isFinite(number) && Math.abs(number) <= max, "Número fora dos limites.");
        return number;
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw invalid(message);
    }
}
