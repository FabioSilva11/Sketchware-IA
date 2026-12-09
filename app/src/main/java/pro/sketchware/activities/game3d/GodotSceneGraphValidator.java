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
    private static final Set<String> MODEL_BOX_FIELDS = Set.of("id", "parent_id", "shape", "name", "tags",
            "active", "visible", "locked", "position", "rotation", "scale", "asset_id", "box_collider");
    private static final Set<String> CHARACTER_FIELDS = Set.of("id", "parent_id", "shape", "name", "tags",
            "active", "visible", "locked", "position", "rotation", "scale", "character_controls");
    private static final Set<String> POINT_LIGHT_FIELDS = Set.of("id", "parent_id", "shape", "name", "tags",
            "active", "visible", "locked", "position", "rotation", "scale", "point_light");
    private static final Set<String> POINT_LIGHT_CONFIG = Set.of("color", "energy", "range");
    private static final int MAX_POINT_LIGHTS = 4;
    private static final int MAX_BOX_COLLIDERS = 24;
    private static final int MAX_PHYSICS_BOXES = 8;
    private static final Set<String> EMITTER_FIELDS = Set.of("amount", "lifetime", "speed", "size", "color", "gravity_y", "spread", "loop");
    private static final Set<String> TERRAIN_FIELDS = Set.of("surface", "heights");
    private static final Set<String> TERRAIN_SURFACES = Set.of("grass", "earth", "stone");
    private static final Set<String> RIGID_BODY_CONFIG = Set.of("mass", "gravity");
    private static final java.util.regex.Pattern POINT_LIGHT_COLOR = java.util.regex.Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Set<String> CHARACTER_CONTROLS = Set.of("speed", "jump");
    private static final Set<String> BOX_FIELDS = Set.of("center", "size");
    private static final Set<String> SHAPES = Set.of("cube", "sphere", "cylinder", "capsule", "plane", "cone", "pyramid", "torus", "platform", "group", "model", "ramp", "triangular_prism", "hemisphere", "character", "hud_button", "hud_joystick", "camera", "point_light", "collider_box", "trigger_box", "spawn_point", "physics_box", "world_text", "particles_3d", "hud_text", "hud_bar", "hud_image", "terrain");
    private static final Set<String> HUD_SHAPES = Set.of("hud_button", "hud_joystick", "hud_text", "hud_bar", "hud_image");
    private static final Set<String> ROOT_LEAF_SINGLETONS = Set.of("character", "hud_button", "hud_joystick", "trigger_box", "spawn_point");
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
        Map<Long, String> shapes = new HashMap<>();
        Set<String> singletonShapes = new HashSet<>();
        int pointLights = 0;
        int boxColliders = 0;
        int physicsBoxes = 0;
        int emitters = 0;
        int hudTexts = 0, hudBars = 0, hudImages = 0;
        long spawnTarget = 0;
        boolean hasExplicitStartupCamera = false;
        for (JsonElement entry : entries) {
            JsonObject node = object(entry);
            String shape = string(node.get("shape"));
            boolean camera = "camera".equals(shape);
            boolean hasCameraPreview = camera && node.has("camera_preview");
            boolean model = "model".equals(shape);
            boolean hasBox = model && node.has("box_collider");
            boolean character = "character".equals(shape);
            boolean hasControls = character && node.has("character_controls");
            boolean hasSpawn = character && node.has("spawn_point_id");
            boolean characterVisual = character && node.has("character_visual");
            boolean pointLight = "point_light".equals(shape);
            boolean terrain = "terrain".equals(shape);
            boolean surfaceTexture = node.has("surface_texture");
            boolean physicsBox = "physics_box".equals(shape);
            boolean worldText = "world_text".equals(shape);
            boolean particleEmitter = "particles_3d".equals(shape);
            boolean hudText = "hud_text".equals(shape);
            boolean hudBar = "hud_bar".equals(shape);
            boolean hudImage = "hud_image".equals(shape);
            boolean joystickLayout = "hud_joystick".equals(shape) && node.has("hud_joystick");
            Set<String> fields = hasBox ? MODEL_BOX_FIELDS : model ? MODEL_FIELDS
                    : hasControls ? CHARACTER_FIELDS : pointLight ? POINT_LIGHT_FIELDS : OBJECT_FIELDS;
            require(SHAPES.contains(shape) && node.size() == fields.size() + (surfaceTexture ? 1 : 0) + (hasCameraPreview ? 1 : 0) + (hasSpawn ? 1 : 0) + (characterVisual ? 1 : 0) + (terrain || physicsBox || worldText || particleEmitter || hudText || hudBar || hudImage || joystickLayout ? 1 : 0)
                    && node.keySet().containsAll(fields));
            if (hasCameraPreview) {
                var preview = primitive(node.get("camera_preview"));
                require(preview.isBoolean());
                if (preview.getAsBoolean()) {
                    require(!hasExplicitStartupCamera);
                    hasExplicitStartupCamera = true;
                }
            }
            if (terrain) {
                JsonObject properties = object(node.get("terrain"));
                require(properties.keySet().equals(TERRAIN_FIELDS)
                        && TERRAIN_SURFACES.contains(string(properties.get("surface"))));
                JsonArray heights = array(properties.get("heights"));
                require(heights.size() == 9);
                for (JsonElement height : heights) number(height, -4, 8);
            }
            if (surfaceTexture) {
                JsonObject texture = object(node.get("surface_texture"));
                require(Game3DNativeDocument.supportsSurfaceTexture(shape)
                        && texture.keySet().equals(Set.of("asset_id", "format"))
                        && Game3DHudImageAssets.isAssetId(string(texture.get("asset_id")))
                        && Game3DHudImageAssets.isSurfaceTextureFormat(string(texture.get("format"))));
            }
            if (characterVisual) {
                var style = object(node.get("character_visual"));
                require((style.keySet().equals(Set.of("asset_id")) || style.keySet().equals(Set.of("asset_id", "clip")))
                        && Game3DModelAssets.isAssetId(string(style.get("asset_id")))
                        && (!style.has("clip") || Game3DCharacterProfile.isClipName(string(style.get("clip")))));
            }
            if (hasSpawn) spawnTarget = integer(node.get("spawn_point_id"), 1, MAX_ID);
            if (particleEmitter) {
                require(++emitters <= Game3DNativeDocument.PARTICLE_EMITTER_LIMIT);
                JsonObject emitter = object(node.get("emitter"));
                require(emitter.keySet().equals(EMITTER_FIELDS));
                require(POINT_LIGHT_COLOR.matcher(string(emitter.get("color"))).matches());
                integer(emitter.get("amount"), 1, 96);
                number(emitter.get("lifetime"), 0.1, 6);
                number(emitter.get("speed"), 0, 20);
                number(emitter.get("size"), 0.02, 1);
                number(emitter.get("gravity_y"), -30, 30);
                number(emitter.get("spread"), 0, 180);
                require(primitive(emitter.get("loop")).isBoolean());
            }
            if (hudText || hudBar) {
                require((hudText ? ++hudTexts : ++hudBars) <= Game3DNativeDocument.HUD_LAYOUT_LIMIT);
                JsonObject layout = object(node.get(shape));
                require(layout.keySet().equals(Set.of(hudText ? "text" : "value", "color", "x", "y", "width", "height")));
                if (hudText) {
                    String caption = label(layout.get("text"), 80);
                    require(caption.codePoints().noneMatch(code -> (code >= 0xD800 && code <= 0xDFFF)
                            || code == 0x2028 || code == 0x2029));
                } else integer(layout.get("value"), 0, 100);
                String color = string(layout.get("color"));
                require(POINT_LIGHT_COLOR.matcher(color).matches()
                        && color.equals(color.toUpperCase(java.util.Locale.ROOT)));
                requireHudBounds(layout);
            }
            if (hudImage) {
                require(++hudImages <= Game3DNativeDocument.HUD_LAYOUT_LIMIT);
                JsonObject layout = object(node.get("hud_image"));
                require(layout.keySet().equals(Set.of("asset_id", "format", "x", "y", "width", "height")));
                require(Game3DHudImageAssets.isAssetId(string(layout.get("asset_id")))
                        && Set.of("png", "jpg", "webp").contains(string(layout.get("format"))));
                requireHudBounds(layout);
            }
            if (joystickLayout) {
                JsonObject layout = object(node.get("hud_joystick"));
                require(layout.keySet().equals(Set.of("x", "y", "width", "height")));
                requireHudBounds(layout);
            }
            if (worldText) {
                String caption = label(node.get("world_text"), 80);
                require(caption.codePoints().noneMatch(code -> (code >= 0xD800 && code <= 0xDFFF)
                        || code == 0x2028 || code == 0x2029));
            }
            if (physicsBox) {
                JsonObject body = object(node.get("rigid_body"));
                require(body.keySet().equals(RIGID_BODY_CONFIG));
                number(body.get("mass"), 0.1, 100);
                require(primitive(body.get("gravity")).isBoolean());
            }
            if (pointLight) {
                JsonObject light = object(node.get("point_light"));
                require(light.keySet().equals(POINT_LIGHT_CONFIG));
                require(POINT_LIGHT_COLOR.matcher(string(light.get("color"))).matches());
                number(light.get("energy"), 0, 4);
                number(light.get("range"), 0.25, 30);
            }
            if (hasControls) {
                JsonObject controls = object(node.get("character_controls"));
                require(controls.keySet().equals(CHARACTER_CONTROLS));
                number(controls.get("speed"), 0.1, 12);
                number(controls.get("jump"), 0.1, 12);
            }
            if (hasBox) {
                JsonObject box = object(node.get("box_collider"));
                require(box.keySet().equals(BOX_FIELDS));
                axes(box.get("center"), -100, 100);
                axes(box.get("size"), 0.01, 100);
            }
            if (model) require(Game3DModelAssets.isAssetId(string(node.get("asset_id"))));
            long id = integer(node.get("id"), 1, Math.min(MAX_ID, nextId - 1));
            long parent = integer(node.get("parent_id"), 0, MAX_ID);
            require(parents.put(id, parent) == null);
            shapes.put(id, shape);
            boolean hud = HUD_SHAPES.contains(shape);
            if (ROOT_LEAF_SINGLETONS.contains(shape)) {
                require(parent == 0 && singletonShapes.add(shape));
            }
            if (hudText || hudBar || hudImage || camera) require(parent == 0);
            if (pointLight) require(parent == 0 && ++pointLights <= MAX_POINT_LIGHTS);
            if ("collider_box".equals(shape)) require(parent == 0 && ++boxColliders <= MAX_BOX_COLLIDERS);
            if (physicsBox) require(parent == 0 && ++physicsBoxes <= MAX_PHYSICS_BOXES);
            label(node.get("name"), 80);
            JsonArray tags = array(node.get("tags"));
            require(tags.size() <= 16);
            Set<String> seen = new HashSet<>();
            for (JsonElement tag : tags) require(seen.add(label(tag, 32)));
            for (String flag : new String[]{"active", "visible", "locked"}) {
                require(primitive(node.get(flag)).isBoolean());
            }
            axes(node.get("position"), hud ? 0 : -1000, hud ? 0 : 1000);
            axes(node.get("rotation"), hud ? 0 : -360000, hud ? 0 : 360000);
            boolean unitScale = hud || "camera".equals(shape) || pointLight || "spawn_point".equals(shape);
            axes(node.get("scale"), unitScale ? 1 : 0.01, unitScale ? 1 : 100);
        }
        require(spawnTarget == 0 || "spawn_point".equals(shapes.get(spawnTarget)));
        for (long id : parents.keySet()) {
            String parentShape = shapes.get(parents.get(id));
            require(parentShape == null || (!ROOT_LEAF_SINGLETONS.contains(parentShape)
                    && !"camera".equals(parentShape) && !"point_light".equals(parentShape) && !"collider_box".equals(parentShape)
                    && !"physics_box".equals(parentShape) && !Game3DNativeDocument.isPositionedHud(parentShape)));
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
        if (scene.has("program")) validateProgram(object(scene.get("program")), shapes);
    }

    private static void validateProgram(JsonObject program, Map<Long, String> objectShapes)
            throws InvalidSceneException {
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
                    long target = Long.parseLong(block.parameters().get(i));
                    String shape = objectShapes.get(target);
                    require(shape != null && Game3DBlockCatalog.acceptsObjectShape(definition.op(), i, shape));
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

    private static void requireHudBounds(JsonObject layout) throws GodotProjectArchive.InvalidSceneException {
        long x = integer(layout.get("x"), 0, 950), y = integer(layout.get("y"), 0, 950);
        long width = integer(layout.get("width"), 50, 1000), height = integer(layout.get("height"), 50, 1000);
        require(x + width <= 1000 && y + height <= 1000);
    }

}
