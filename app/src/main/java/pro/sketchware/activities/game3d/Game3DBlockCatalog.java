package pro.sketchware.activities.game3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.*;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ResultKind.*;

/**
 * Typed definitions for the native 3D block editor, independent of Android Views and the 2D catalog.
 *
 * <p>Native adapter mapping: copy op/spec/nativeType/color into BlockBean's opCode/spec/type/color
 * and nativeDefaults into a new parameters list. Only expression sockets may contain a reporter
 * reference; a numeric inline value is converted to a number literal before serialization.
 * bodyCount is the number of available C-shaped substacks (currently only subStack1); nextBlock
 * links statements, not reporters. Resolve object-picker IDs against the owning scene; empty
 * picker defaults are deliberately not executable. Events label lane roots and are not executable palette blocks.
 * Never use a display spec or its contents as executable code.
 */
public final class Game3DBlockCatalog {
    static final int MAX_CODE_SOURCE_LENGTH = 16_384;
    private static final Pattern NUMERIC_TEXT = Pattern.compile(
            "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    private static final Pattern OBJECT_ID_TEXT = Pattern.compile("[1-9][0-9]{0,9}");
    private static final Pattern VARIABLE_TEXT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,31}");

    public enum ResultKind {
        STATEMENT, NUMBER, BOOLEAN
    }

    public enum ArgumentKind {
        NUMBER_LITERAL("%d", "0", null),
        BOOLEAN_LITERAL("%m.bool", "true", null),
        VARIABLE_NAME("%s", "valor", null),
        CODE_SOURCE("%s", "", null),
        HUD_TEXT_LITERAL("%s", "Texto", null),
        CLIP_NAME("%s", "", null),
        OBJECT_ID("%m.game3dObject", "", null),
        SCENE_ID("%m.game3dScene", "", null),
        NUMBER_EXPRESSION("%d", "0", NUMBER),
        BOOLEAN_EXPRESSION("%b", "", BOOLEAN);

        private final String token;
        private final String initial;
        private final ResultKind reporter;

        ArgumentKind(String token, String initial, ResultKind reporter) {
            this.token = token;
            this.initial = initial;
            this.reporter = reporter;
        }

        public String nativeToken() { return token; }
        public String nativeDefault() { return initial; }

        public boolean acceptsReporter(ResultKind kind) {
            return reporter != null && reporter == kind;
        }

        /** Validation of native input text only; does not traverse or validate a program graph. */
        public boolean acceptsNativeLiteral(String text) {
            if (this == CODE_SOURCE) {
                if (text == null || text.length() > MAX_CODE_SOURCE_LENGTH) return false;
                return text.codePoints().noneMatch(cp -> cp >= 0xd800 && cp <= 0xdfff);
            }
            if (this == HUD_TEXT_LITERAL) {
                if (text == null || text.codePointCount(0, text.length()) > 80) return false;
                return text.codePoints().noneMatch(cp -> cp < 32 || cp == 0x2028 || cp == 0x2029
                        || cp >= 0xd800 && cp <= 0xdfff);
            }
            if (text == null || text.length() > 64) return false;
            return switch (this) {
                case NUMBER_LITERAL, NUMBER_EXPRESSION -> NUMERIC_TEXT.matcher(text).matches()
                        && Math.abs(Double.parseDouble(text)) <= 1_000_000;
                case BOOLEAN_LITERAL -> "true".equals(text) || "false".equals(text);
                case VARIABLE_NAME -> VARIABLE_TEXT.matcher(text).matches();
                case CLIP_NAME -> Game3DCharacterProfile.isClipName(text);
                case OBJECT_ID, SCENE_ID -> OBJECT_ID_TEXT.matcher(text).matches()
                        && Long.parseLong(text) <= Integer.MAX_VALUE;
                case BOOLEAN_EXPRESSION, CODE_SOURCE, HUD_TEXT_LITERAL -> false;
            };
        }
    }

    public record BlockDef(String op, String categoryId, String spec, String nativeType, int color,
                           ResultKind result, List<ArgumentKind> arguments, int bodyCount) {
        public BlockDef {
            arguments = List.copyOf(arguments);
            if (bodyCount < 0 || bodyCount > 1 || (bodyCount != 0 && result != STATEMENT)) {
                throw new IllegalArgumentException("Invalid count for native substacks");
            }
        }

        public int arity() { return arguments.size(); }

        public List<String> nativeDefaults() {
            var defaults = new ArrayList<String>();
            for (ArgumentKind kind : arguments) defaults.add(kind.nativeDefault());
            return List.copyOf(defaults);
        }

        public boolean accepts(List<ArgumentKind> actual, int availableBodies) {
            return arguments.equals(actual) && bodyCount == availableBodies;
        }

        boolean matchesNativeSpec() {
            int index = 0;
            for (String part : spec.split(" ")) {
                if (!part.startsWith("%")) continue;
                if (index == arguments.size() || !part.equals(arguments.get(index++).nativeToken())) return false;
            }
            return index == arguments.size();
        }
    }

    public record CategoryDef(String id, String title, int color, List<BlockDef> blocks) {
        public CategoryDef {
            blocks = List.copyOf(blocks);
        }
    }

    public record EventDef(String id, String title) {}

    private static final List<CategoryDef> CATEGORIES = List.of(
            category("motion", "Movimento 3D", 0xFF4C97FF,
                    block("set_xyz", "posicionar %m.game3dObject em X: %d Y: %d Z: %d", STATEMENT, 0,
                            OBJECT_ID, NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("move_xyz", "mover %m.game3dObject em X: %d Y: %d Z: %d", STATEMENT, 0,
                            OBJECT_ID, NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("get_x", "posição X de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("get_y", "posição Y de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("get_z", "posição Z de %m.game3dObject", NUMBER, 0, OBJECT_ID)),
            category("operators", "Operadores", 0xFF59C059,
                    block("number", "número %d", NUMBER, 0, NUMBER_LITERAL),
                    block("add", "%d + %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("subtract", "%d − %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("multiply", "%d × %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("divide", "%d ÷ %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("absolute", "valor absoluto de %d", NUMBER, 0, NUMBER_EXPRESSION),
                    block("minimum", "menor entre %d e %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("maximum", "maior entre %d e %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("remainder", "resto de %d ÷ %d", NUMBER, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION)),
            category("conditions", "Condições", 0xFF59A85B,
                    block("boolean", "valor lógico %m.bool", BOOLEAN, 0, BOOLEAN_LITERAL),
                    block("less_than", "%d < %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("greater_than", "%d > %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("equal", "%d = %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("less_or_equal", "%d ≤ %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("greater_or_equal", "%d ≥ %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("not_equal", "%d ≠ %d", BOOLEAN, 0, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("and", "%b e %b", BOOLEAN, 0, BOOLEAN_EXPRESSION, BOOLEAN_EXPRESSION),
                    block("or", "%b ou %b", BOOLEAN, 0, BOOLEAN_EXPRESSION, BOOLEAN_EXPRESSION),
                    block("not", "não %b", BOOLEAN, 0, BOOLEAN_EXPRESSION)),
            category("variables", "Variáveis", 0xFFEE7D16,
                    block("get_var", "valor de %s", NUMBER, 0, VARIABLE_NAME),
                    block("set_var", "definir %s como %d", STATEMENT, 0, VARIABLE_NAME, NUMBER_EXPRESSION)),
            category("control", "Controle", 0xFFE1A91A,
                    block("if", "se %b então", STATEMENT, 1, BOOLEAN_EXPRESSION),
                    block("repeat", "repetir %d vezes", STATEMENT, 1, NUMBER_EXPRESSION)),
            category("input", "Controles", 0xFFCB6D21,
                    block("joystick_x", "eixo X de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("joystick_y", "eixo Y de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("button_pressed", "%m.game3dObject pressionado", BOOLEAN, 0, OBJECT_ID)),
            category("physics", "Física 3D", 0xFF407399,
                    block("set_velocity", "definir velocidade de %m.game3dObject em X: %d Y: %d Z: %d", STATEMENT, 0,
                            OBJECT_ID, NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION),
                    block("get_velocity_x", "velocidade X de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("get_velocity_y", "velocidade Y de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("get_velocity_z", "velocidade Z de %m.game3dObject", NUMBER, 0, OBJECT_ID),
                    block("is_grounded", "%m.game3dObject no chão", BOOLEAN, 0, OBJECT_ID)),
            category("camera", "Câmera", 0xFF6352BD,
                    block("set_active_camera", "usar câmera %m.game3dObject", STATEMENT, 0, OBJECT_ID),
                    block("set_camera_target", "fazer câmera %m.game3dObject seguir %m.game3dObject",
                            STATEMENT, 0, OBJECT_ID, OBJECT_ID),
                    block("clear_camera_target", "remover alvo da câmera %m.game3dObject",
                            STATEMENT, 0, OBJECT_ID)),
            category("scene", "Cena", 0xFF8051B7,
                    block("switch_scene", "trocar para cena %m.game3dScene", STATEMENT, 0, SCENE_ID)),
            category("hud", "HUD", 0xFF167E91,
                    block("set_hud_text", "definir texto de %m.game3dObject para %s", STATEMENT, 0,
                            OBJECT_ID, HUD_TEXT_LITERAL),
                    block("set_hud_bar", "definir barra de %m.game3dObject para %d", STATEMENT, 0,
                            OBJECT_ID, NUMBER_EXPRESSION)),
            category("animation", "Animação", 0xFFC04F82,
                    block("play_character_animation", "tocar animação de %m.game3dObject clipe %s", STATEMENT, 0, OBJECT_ID, CLIP_NAME),
                    block("stop_character_animation", "parar animação de %m.game3dObject", STATEMENT, 0, OBJECT_ID)),
            category("source", "Código", 0xFF7558BC,
                    block("add_source", "Add Source %s", STATEMENT, 0, CODE_SOURCE)));

    private static final List<EventDef> EVENTS = List.of(
            new EventDef("start", "Ao iniciar"),
            new EventDef("update", "A cada atualização"),
            new EventDef("button_press", "Ao pressionar o botão"),
            new EventDef("trigger_enter", "Ao entrar no gatilho"),
            new EventDef("trigger_exit", "Ao sair do gatilho"));

    // Compatibility only. Never expose these blocks as new palette entries.
    private static final CategoryDef RETIRED = category("legacy_input", "Legado", 0xFF756A62,
            block("bind_joystick", "Legado: conectar joystick a %m.game3dObject", STATEMENT, 0, OBJECT_ID),
            block("bind_jump", "Legado: conectar botão de pulo a %m.game3dObject", STATEMENT, 0, OBJECT_ID));
    private static final Map<String, BlockDef> BY_OP = index();

    private Game3DBlockCatalog() {}

    public static List<CategoryDef> categories() { return CATEGORIES; }
    static List<CategoryDef> categoriesForEvent(String event) {
        if (allowsSceneSwitch(event)) return CATEGORIES;
        return CATEGORIES.stream().filter(category -> !"scene".equals(category.id())).toList();
    }

    static boolean allowsSceneSwitch(String event) {
        return "button_press".equals(event) || "trigger_enter".equals(event) || "trigger_exit".equals(event);
    }

    public static List<EventDef> events() { return EVENTS; }
    public static BlockDef find(String op) { return BY_OP.get(op); }

    public static boolean isRetired(String op) {
        return "bind_joystick".equals(op) || "bind_jump".equals(op);
    }

    public static boolean isCharacterBinding(String op) {
        return isRetired(op);
    }

    /** The scene shape required by a typed object picker, or null for an unrestricted object ID. */
    public static String requiredObjectShape(String op) {
        return requiredObjectShape(op, 0);
    }

    public static String requiredObjectShape(String op, int argumentIndex) {
        if (op == null || argumentIndex != 0) return null;
        return switch (op) {
            case "set_active_camera", "set_camera_target", "clear_camera_target" -> "camera";
            case "joystick_x", "joystick_y" -> "hud_joystick";
            case "button_pressed" -> "hud_button";
            case "set_hud_text" -> "hud_text";
            case "set_hud_bar" -> "hud_bar";
            case "set_velocity", "get_velocity_x", "get_velocity_y", "get_velocity_z", "is_grounded",
                 "bind_joystick", "bind_jump", "play_character_animation", "stop_character_animation" -> "character";
            default -> null;
        };
    }

    /** Match exact typed targets; screen-space HUD nodes are never valid world-transform targets. */
    public static boolean acceptsObjectShape(String op, String actualShape) {
        return acceptsObjectShape(op, 0, actualShape);
    }

    public static boolean acceptsObjectShape(String op, int argumentIndex, String actualShape) {
        String requiredShape = requiredObjectShape(op, argumentIndex);
        if (requiredShape != null) return requiredShape.equals(actualShape);
        if (op == null) return false;
        return switch (op) {
            case "set_camera_target" -> argumentIndex == 1 && actualShape != null
                    && !actualShape.startsWith("hud_") && !"camera".equals(actualShape);
            case "set_xyz", "move_xyz" ->
                    actualShape != null && !actualShape.startsWith("hud_") && !"physics_box".equals(actualShape);
            case "get_x", "get_y", "get_z" ->
                    actualShape != null && !actualShape.startsWith("hud_");
            default -> true;
        };
    }

    public static EventDef findEvent(String id) {
        for (EventDef event : EVENTS) {
            if (event.id().equals(id)) return event;
        }
        return null;
    }

    private record Entry(String op, String spec, ResultKind result, int bodyCount, List<ArgumentKind> arguments) {}

    private static Entry block(String op, String spec, ResultKind result, int bodyCount, ArgumentKind... args) {
        return new Entry(op, spec, result, bodyCount, List.of(args));
    }

    private static CategoryDef category(String id, String title, int color, Entry... entries) {
        List<BlockDef> blocks = new ArrayList<>();
        for (Entry entry : entries) {
            String type = switch (entry.result()) {
                case NUMBER -> "d";
                case BOOLEAN -> "b";
                case STATEMENT -> entry.bodyCount() == 0 ? " " : "c";
            };
            blocks.add(new BlockDef(entry.op(), id, entry.spec(), type, color,
                    entry.result(), entry.arguments(), entry.bodyCount()));
        }
        return new CategoryDef(id, title, color, blocks);
    }

    private static Map<String, BlockDef> index() {
        Map<String, BlockDef> index = new LinkedHashMap<>();
        for (CategoryDef category : CATEGORIES) indexCategory(category, index);
        indexCategory(RETIRED, index);
        return Collections.unmodifiableMap(index);
    }

    private static void indexCategory(CategoryDef category, Map<String, BlockDef> index) {
        for (BlockDef block : category.blocks()) {
            if (index.put(block.op(), block) != null || !block.matchesNativeSpec()) {
                throw new IllegalStateException("Invalid 3D block definition: " + block.op());
            }
        }
    }
}
