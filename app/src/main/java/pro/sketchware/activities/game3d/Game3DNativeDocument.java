package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Native editor's v4 document. Mutate on a single controller thread. Never returns live JSON. */
public final class Game3DNativeDocument {
    static final int HISTORY_LIMIT = 32;
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("cube", "Cubo"), Map.entry("sphere", "Esfera"), Map.entry("cylinder", "Cilindro"),
            Map.entry("capsule", "Cápsula"), Map.entry("plane", "Plano"), Map.entry("cone", "Cone"),
            Map.entry("pyramid", "Pirâmide"), Map.entry("torus", "Toro"), Map.entry("platform", "Plataforma"),
            Map.entry("group", "Objeto vazio"), Map.entry("ramp", "Rampa"), Map.entry("terrain", "Terreno"),
            Map.entry("triangular_prism", "Prisma triangular"), Map.entry("hemisphere", "Hemisfério"),
            Map.entry("character", "Personagem"), Map.entry("camera", "Câmera"),
            Map.entry("world_text", "Texto 3D"), Map.entry("particles_3d", "Partículas 3D"), Map.entry("point_light", "Luz pontual"), Map.entry("collider_box", "Colisor de caixa"),
            Map.entry("trigger_box", "Gatilho"),
            Map.entry("spawn_point", "Ponto de início"),
            Map.entry("physics_box", "Corpo físico (caixa)"),
            Map.entry("hud_button", "Botão"),
            Map.entry("hud_joystick", "Joystick"), Map.entry("hud_text", "Texto HUD"), Map.entry("hud_bar", "Barra HUD"),
            Map.entry("hud_image", "Imagem HUD"));
    private static final Set<String> UPDATABLE = Set.of("parent_id", "shape", "name", "tags", "active",
            "visible", "locked", "position", "rotation", "scale", "world_text", "emitter", "hud_text", "hud_bar", "hud_joystick", "hud_image");
    private static final Set<String> LEGACY_SHAPES = Set.of("sphere", "cylinder", "platform");

    // Each held authoring map is immutable within this class; ordinary scene edits share it.
    private record HistoryEntry(JsonObject graph, JsonObject floating) {}
    private JsonObject state = empty();
    private JsonObject floating = new JsonObject();
    private final ArrayDeque<HistoryEntry> past = new ArrayDeque<>();
    private final ArrayDeque<HistoryEntry> future = new ArrayDeque<>();

    public Game3DNativeDocument() {
        state.getAsJsonArray("objects").add(record(1, "cube", axes(0, 0, 0)));
        state.getAsJsonArray("objects").add(record(2, "cube", axes(-2, 0, 0)));
        state.getAsJsonArray("objects").add(record(3, "cube", axes(1, 0, -2)));
        state.addProperty("next_id", 4);
    }

    public JsonObject snapshot() { return state.deepCopy(); }

    /** Returns a detached typed program, or an empty program when the optional field is absent. */
    public JsonObject getProgram() {
        return state.has("program") ? state.getAsJsonObject("program").deepCopy() : new JsonObject();
    }

    /** Commits a complete typed program as one undoable edit; null removes the optional field. */
    public boolean setProgram(JsonObject program) {
        JsonObject next = snapshot();
        if (program == null) next.remove("program");
        else next.add("program", program);
        return commit(next);
    }

    JsonObject floatingSnapshot() { return floating.deepCopy(); }

    boolean matchesFloating(JsonObject other) {
        return other == null ? floating.isEmpty() : floating.equals(other);
    }

    JsonArray floatingForEvent(String event) {
        var islands = floating.getAsJsonArray(event);
        return islands == null ? new JsonArray() : islands.deepCopy();
    }

    boolean setProgramAndFloating(JsonObject program, String event, JsonArray islands) {
        if (Game3DBlockCatalog.findEvent(event) == null || islands == null) return false;
        try {
            Game3DFloatingBlocksCodec.validate(islands);
        } catch (RuntimeException invalid) {
            return false;
        }
        var next = snapshot();
        if (program == null || program.isEmpty()) next.remove("program");
        else next.add("program", program);
        if (getProgram().equals(program)) {
            // A draft-only edit shouldn't normalize a legacy explicit empty program.
            next = state;
        }
        var nextFloating = floating;
        var current = floating.getAsJsonArray(event);
        if (!(current == null ? islands.isEmpty() : current.equals(islands))) {
            nextFloating = new JsonObject();
            for (var entry : floating.entrySet()) {
                if (!entry.getKey().equals(event)) nextFloating.add(entry.getKey(), entry.getValue());
            }
            if (!islands.isEmpty()) nextFloating.add(event, islands.deepCopy());
        }
        return commit(next, nextFloating);
    }

    static boolean validFloatingScene(JsonObject floating) {
        if (floating == null) return false;
        try {
            for (var event : floating.entrySet()) {
                if (Game3DBlockCatalog.findEvent(event.getKey()) == null) return false;
                var islands = event.getValue().getAsJsonArray();
                if (islands.isEmpty()) return false;
                Game3DFloatingBlocksCodec.validate(islands);
            }
            return true;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    public List<JsonObject> objects() {
        var result = new ArrayList<JsonObject>();
        for (JsonElement object : state.getAsJsonArray("objects")) result.add(object.getAsJsonObject().deepCopy());
        return List.copyOf(result);
    }

    public JsonObject getObject(int id) {
        JsonObject object = find(state, id);
        return object == null ? null : object.deepCopy();
    }

    public boolean load(JsonObject snapshot) {
        return load(snapshot, new JsonObject());
    }

    boolean load(JsonObject snapshot, JsonObject floating) {
        if (!valid(snapshot) || !validFloatingScene(floating)) return false;
        replace(snapshot.deepCopy(), floating.deepCopy());
        return true;
    }

    /** Load exact canonical v4 bytes. Existing in-memory edits survive validation/read failures. */
    public boolean open(Path path) {
        try {
            replace(GodotSceneGraphValidator.parse(readBounded(path)));
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    /** Explicitly read and migrate v1-v3 without modifying the source file. */
    public boolean openLegacy(Path path) {
        try (JsonReader reader = new JsonReader(new InputStreamReader(new ByteArrayInputStream(readBounded(path)),
                StandardCharsets.UTF_8.newDecoder()))) {
            reader.setStrictness(Strictness.STRICT);
            JsonObject legacy = strictRead(reader, 1).getAsJsonObject();
            return reader.peek() == JsonToken.END_DOCUMENT && importLegacy(legacy);
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    public boolean save(Path path) {
        Path temp = null;
        try {
            if (path == null) return false;
            Path destination = path.toAbsolutePath();
            if (Files.isSymbolicLink(destination)) return false;
            byte[] bytes = state.toString().getBytes(StandardCharsets.UTF_8);
            GodotSceneGraphValidator.parse(bytes);
            temp = Files.createTempFile(destination.getParent(), "scene3d-", ".tmp");
            try (FileChannel output = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer data = ByteBuffer.wrap(bytes);
                while (data.hasRemaining()) output.write(data);
                output.force(true);
            }
            // Do not fall back to a non-atomic or delete-then-rename overwrite.
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            temp = null;
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        } finally {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
        }
    }

    public int insert(String shape, double x, double y, double z) {
        if (shape == null || !LABELS.containsKey(shape)) return 0;
        if ("physics_box".equals(shape)) return countShape(shape) >= PHYSICS_BOX_LIMIT ? 0
                : insertObject(shape, LABELS.get(shape), null, x, y + 3.0, z);
        if ("spawn_point".equals(shape) && hasShape(shape)) return 0;
        if ("trigger_box".equals(shape) && hasShape(shape)) return 0;
        if ("collider_box".equals(shape) && countShape(shape) >= BOX_COLLIDER_LIMIT) return 0;
        if ("particles_3d".equals(shape) && countShape(shape) >= PARTICLE_EMITTER_LIMIT) return 0;
        if ("camera".equals(shape)) return insertObject(shape, LABELS.get(shape), null, x, y + 3.0, z);
        if ("point_light".equals(shape)) return countShape(shape) >= POINT_LIGHT_LIMIT ? 0
                : insertObject(shape, LABELS.get(shape), null, x, y + 1.8, z);
        if ("hud_image".equals(shape)) return 0;
        if (isPositionedHud(shape)) return insertPositionedHud(shape,
                "hud_joystick".equals(shape) ? 40 : 80,
                "hud_joystick".equals(shape) ? 720 : 80);
        if (isHudShape(shape)) {
            if (hasShape(shape)) return 0;
            return insertObject(shape, LABELS.get(shape), null, 0, 0, 0);
        }
        return insertObject(shape, LABELS.get(shape), null, x, y, z);
    }

    /** Insert at a caller-chosen local position. The asset store verifies blob availability separately. */
    public int insertModel(String assetId, String name, double x, double y, double z) {
        if (!Game3DModelAssets.isAssetId(assetId)) return 0;
        String finalName = name == null || name.trim().isEmpty() ? "Modelo 3D" : name.trim();
        return insertObject("model", finalName, assetId, x, y, z);
    }

    /** Deliberately uses the origin; placement tools should pass an explicit position. */
    public int insertModel(String assetId, String name) {
        return insertModel(assetId, name, 0, 0, 0);
    }

    int insertPositionedHud(String shape, int screenX, int screenY) {
        boolean joystick = "hud_joystick".equals(shape);
        if ("hud_image".equals(shape) || !isPositionedHud(shape) || countShape(shape) >= (joystick ? 1 : HUD_LAYOUT_LIMIT)) return 0;
        var layout = hudBox(shape, screenX, screenY);
        return insertObject(shape, LABELS.get(shape), null, 0, 0, 0, layout);
    }

    int insertHudImage(Game3DHudImageAssets.Asset asset, int screenX, int screenY) {
        String shape = "hud_image";
        if (asset == null || asset.format() == null || !Game3DHudImageAssets.isAssetId(asset.id())
                || countShape(shape) >= HUD_LAYOUT_LIMIT) return 0;
        var layout = hudBox(shape, screenX, screenY);
        layout.addProperty("asset_id", asset.id());
        layout.addProperty("format", asset.format().extension);
        return insertObject(shape, LABELS.get(shape), null, 0, 0, 0, layout);
    }

    int insertHudText(int screenX, int screenY) {
        return insertPositionedHud("hud_text", screenX, screenY);
    }

    private static JsonObject hudBox(String shape, int x, int y) {
        var layout = new JsonObject();
        if (!"hud_joystick".equals(shape) && !"hud_image".equals(shape)) {
            boolean bar = "hud_bar".equals(shape);
            if (bar) layout.addProperty("value", 100);
            else layout.addProperty("text", "Texto");
            layout.addProperty("color", bar ? "#22C55E" : "#FFFFFF");
        }
        layout.addProperty("x", x);
        layout.addProperty("y", y);
        layout.addProperty("width", defaultHudWidth(shape));
        layout.addProperty("height", defaultHudHeight(shape));
        return layout;
    }

    static JsonObject hudLayoutForEditor(JsonObject node) {
        String shape = node.get("shape").getAsString();
        // A legacy Joystick still uses its original runtime dock until the user drags it.
        return node.has(shape) ? node.getAsJsonObject(shape) : hudBox(shape, 40, 720);
    }

    static boolean isPositionedHud(String shape) {
        return "hud_text".equals(shape) || "hud_bar".equals(shape) || "hud_joystick".equals(shape) || "hud_image".equals(shape);
    }

    static int defaultHudWidth(String shape) {
        return "hud_image".equals(shape) ? 300 : "hud_joystick".equals(shape) ? 260 : "hud_bar".equals(shape) ? 360 : HUD_TEXT_WIDTH;
    }

    static int defaultHudHeight(String shape) {
        return "hud_image".equals(shape) ? 220 : "hud_joystick".equals(shape) ? 240 : "hud_bar".equals(shape) ? 80 : HUD_TEXT_HEIGHT;
    }

    private int insertObject(String shape, String name, String assetId, double x, double y, double z) {
        return insertObject(shape, name, assetId, x, y, z, null);
    }

    private int insertObject(String shape, String name, String assetId, double x, double y, double z,
                             JsonObject hudLayout) {
        JsonObject next = snapshot();
        long id = next.get("next_id").getAsLong();
        if (id > Integer.MAX_VALUE) return 0;
        JsonObject inserted = record((int) id, shape, axes(x, y, z));
        inserted.addProperty("name", name);
        if ("camera".equals(shape)) {
            inserted.add("rotation", axes(-18, 0, 0));
            inserted.addProperty("camera_preview", false);
        }
        if (isTerrain(inserted)) {
            inserted.add("scale", axes(16, 1, 16));
            inserted.add("terrain", terrainProfile("grass", new double[TERRAIN_POINT_COUNT]));
        }
        if (isPointLight(inserted)) inserted.add("point_light", pointLight("#FFFFFF", 1.4, 6.0));
        if (isPhysicsBox(inserted)) inserted.add("rigid_body", rigidBody(1.0, true));
        if (isWorldText(inserted)) inserted.addProperty("world_text", "Texto");
        if (hudLayout != null) inserted.add(shape, hudLayout);
        if (isEmitter(inserted)) {
            var emitter = new JsonObject();
            emitter.addProperty("amount", 24);
            emitter.addProperty("lifetime", 1.5);
            emitter.addProperty("speed", 3.0);
            emitter.addProperty("size", 0.16);
            emitter.addProperty("color", "#FFAA40");
            emitter.addProperty("gravity_y", -2.0);
            emitter.addProperty("spread", 35.0);
            emitter.addProperty("loop", true);
            inserted.add("emitter", emitter);
        }
        if (assetId != null) inserted.addProperty("asset_id", assetId);
        next.getAsJsonArray("objects").add(inserted);
        next.addProperty("next_id", id + 1);
        return commit(next) ? (int) id : 0;
    }

    public boolean rename(int id, String name) {
        JsonObject patch = new JsonObject();
        patch.addProperty("name", name);
        return updateObject(id, patch);
    }

    public boolean transform(int id, double[] position, double[] rotation, double[] scale) {
        if (!xyz(position) || !xyz(rotation) || !xyz(scale)) return false;
        JsonObject patch = new JsonObject();
        patch.add("position", axes(position));
        patch.add("rotation", axes(rotation));
        patch.add("scale", axes(scale));
        return updateObject(id, patch);
    }

    /** A linked scale edit sets all three axes to x as one undoable action. */
    public boolean setScale(int id, double x, double y, double z, boolean linked) {
        JsonObject patch = new JsonObject();
        patch.add("scale", linked ? axes(x, x, x) : axes(x, y, z));
        return updateObject(id, patch);
    }

    /** Null center and size remove the optional GLB collider. Coordinates are model-local. */
    boolean setModelBoxCollider(int id, double[] center, double[] size) {
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (object == null || locked(object) || !"model".equals(object.get("shape").getAsString())) return false;
        if (center == null && size == null) {
            object.remove("box_collider");
        } else {
            if (!xyz(center) || !xyz(size)) return false;
            JsonObject box = new JsonObject();
            box.add("center", axes(center));
            box.add("size", axes(size));
            object.add("box_collider", box);
        }
        return commit(next);
    }

    static boolean isHudShape(String shape) {
        return "hud_button".equals(shape) || "hud_joystick".equals(shape) || isPositionedHud(shape);
    }

    static boolean isHudObject(JsonObject object) {
        return object != null && isHudShape(object.get("shape").getAsString());
    }

    static boolean isCamera(JsonObject object) {
        return object != null && "camera".equals(object.get("shape").getAsString());
    }

    static final int POINT_LIGHT_LIMIT = 4;
    static final int BOX_COLLIDER_LIMIT = 24;
    static final int PHYSICS_BOX_LIMIT = 8;
    static final int PARTICLE_EMITTER_LIMIT = 8;
    static final int HUD_LAYOUT_LIMIT = 16;
    static final int HUD_TEXT_WIDTH = 340;
    static final int HUD_TEXT_HEIGHT = 100;

    static boolean isEmitter(JsonObject object) {
        return object != null && "particles_3d".equals(object.get("shape").getAsString());
    }

    static final int TERRAIN_GRID_SIZE = 3;
    static final int TERRAIN_POINT_COUNT = TERRAIN_GRID_SIZE * TERRAIN_GRID_SIZE;
    static final double TERRAIN_MIN_HEIGHT = -4;
    static final double TERRAIN_MAX_HEIGHT = 8;
    private static final Set<String> TERRAIN_SURFACES = Set.of("grass", "earth", "stone");
    private static final Set<String> TEXTURABLE_SHAPES = Set.of("terrain", "cube", "plane", "platform", "ramp");

    static boolean isTerrain(JsonObject object) {
        return object != null && "terrain".equals(object.get("shape").getAsString());
    }

    private static JsonObject terrainProfile(String surface, double[] heights) {
        var profile = new JsonObject();
        profile.addProperty("surface", surface);
        var samples = new JsonArray(heights.length);
        for (double height : heights) samples.add(height);
        profile.add("heights", samples);
        return profile;
    }

    boolean setTerrain(int id, String surface, double[] heights) {
        if (surface == null || !TERRAIN_SURFACES.contains(surface)
                || heights == null || heights.length != TERRAIN_POINT_COUNT) return false;
        double[] samples = heights.clone();
        for (double height : samples) {
            if (!Double.isFinite(height) || height < TERRAIN_MIN_HEIGHT || height > TERRAIN_MAX_HEIGHT) {
                return false;
            }
        }
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (!isTerrain(object) || locked(object)) return false;
        object.add("terrain", terrainProfile(surface, samples));
        return commit(next);
    }

    static boolean supportsSurfaceTexture(String shape) {
        return shape != null && TEXTURABLE_SHAPES.contains(shape);
    }

    boolean setSurfaceTexture(int id, String assetId, String format) {
        if (!Game3DHudImageAssets.isAssetId(assetId) || !Game3DHudImageAssets.isSurfaceTextureFormat(format)) return false;
        JsonObject next = snapshot();
        JsonObject target = find(next, id);
        if (target == null || locked(target) || !supportsSurfaceTexture(target.get("shape").getAsString())) return false;
        var texture = new JsonObject();
        texture.addProperty("asset_id", assetId);
        texture.addProperty("format", format);
        target.add("surface_texture", texture);
        return commit(next);
    }

    boolean clearSurfaceTexture(int id) {
        JsonObject next = snapshot();
        JsonObject target = find(next, id);
        if (target == null || locked(target) || !supportsSurfaceTexture(target.get("shape").getAsString())) return false;
        target.remove("surface_texture");
        return commit(next);
    }

    static boolean isWorldText(JsonObject object) {
        return object != null && "world_text".equals(object.get("shape").getAsString());
    }

    static boolean isPointLight(JsonObject object) {
        return object != null && "point_light".equals(object.get("shape").getAsString());
    }

    static boolean isBoxCollider(JsonObject object) {
        return object != null && "collider_box".equals(object.get("shape").getAsString());
    }

    static boolean isTrigger(JsonObject object) {
        return object != null && "trigger_box".equals(object.get("shape").getAsString());
    }

    static boolean isSpawnPoint(JsonObject object) {
        return object != null && "spawn_point".equals(object.get("shape").getAsString());
    }

    static boolean isPhysicsBox(JsonObject object) {
        return object != null && "physics_box".equals(object.get("shape").getAsString());
    }

    private static JsonObject rigidBody(double mass, boolean gravity) {
        var result = new JsonObject();
        result.addProperty("mass", mass);
        result.addProperty("gravity", gravity);
        return result;
    }

    boolean setPhysicsBox(int id, double mass, boolean gravity) {
        if (!Double.isFinite(mass) || mass < .1 || mass > 100) return false;
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (!isPhysicsBox(object) || locked(object)) return false;
        object.add("rigid_body", rigidBody(mass, gravity));
        return commit(next);
    }

    boolean setSpawnPoint(int actorId, int markerId) {
        JsonObject next = snapshot();
        JsonObject actor = find(next, actorId);
        if (actor == null || locked(actor) || !"character".equals(actor.get("shape").getAsString())) return false;
        if (markerId == 0) actor.remove("spawn_point_id");
        else {
            if (markerId < 0 || !isSpawnPoint(find(next, markerId))) return false;
            actor.addProperty("spawn_point_id", markerId);
        }
        return commit(next);
    }

    boolean isAssignedSpawnPoint(int id) {
        if (!isSpawnPoint(find(state, id))) return false;
        for (var item : state.getAsJsonArray("objects")) {
            JsonObject object = item.getAsJsonObject();
            if (object.has("spawn_point_id") && object.get("spawn_point_id").getAsInt() == id) return true;
        }
        return false;
    }

    private static JsonObject pointLight(String color, double energy, double range) {
        var light = new JsonObject();
        light.addProperty("color", color);
        light.addProperty("energy", energy);
        light.addProperty("range", range);
        return light;
    }

    boolean setPointLight(int id, String color, double energy, double range) {
        if (color == null || !color.matches("#[0-9A-Fa-f]{6}") || !Double.isFinite(energy) || energy < 0 || energy > 4
                || !Double.isFinite(range) || range < .25 || range > 30) return false;
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (!isPointLight(object) || locked(object)) return false;
        object.add("point_light", pointLight(color.toUpperCase(java.util.Locale.ROOT), energy, range));
        return commit(next);
    }

    int cameraPreviewId() {
        int legacyVisible = 0;
        int legacyHidden = 0;
        for (JsonElement entry : state.getAsJsonArray("objects")) {
            JsonObject camera = entry.getAsJsonObject();
            if (!isCamera(camera)) continue;
            int id = camera.get("id").getAsInt();
            if (camera.has("camera_preview")) {
                if (camera.get("camera_preview").getAsBoolean()) return id;
            } else if (camera.get("active").getAsBoolean()) {
                if (camera.get("visible").getAsBoolean()) {
                    if (legacyVisible == 0) legacyVisible = id;
                } else if (legacyHidden == 0) legacyHidden = id;
            }
        }
        return legacyVisible != 0 ? legacyVisible : legacyHidden;
    }

    boolean setCameraPreview(int id, boolean enabled) {
        JsonObject next = snapshot();
        JsonObject target = find(next, id);
        if (!isCamera(target) || locked(target)) return false;
        if ((cameraPreviewId() == id) == enabled) return true;

        for (JsonElement entry : next.getAsJsonArray("objects")) {
            JsonObject camera = entry.getAsJsonObject();
            if (!isCamera(camera)) continue;
            // Legacy "active" meant startup selection, not runtime availability.
            if (!camera.has("camera_preview")) camera.addProperty("active", true);
            camera.addProperty("camera_preview", camera == target && enabled);
        }
        return commit(next);
    }

    boolean hasCharacter() { return hasShape("character"); }

    boolean hasShape(String shape) {
        return countShape(shape) > 0;
    }

    int countShape(String shape) {
        int count = 0;
        for (var entry : state.getAsJsonArray("objects"))
            if (shape.equals(entry.getAsJsonObject().get("shape").getAsString())) count++;
        return count;
    }

    boolean setCharacterControls(int id, double speed, double jump) {
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (object == null || locked(object) || !"character".equals(object.get("shape").getAsString())) return false;
        JsonObject controls = new JsonObject();
        controls.addProperty("speed", speed);
        controls.addProperty("jump", jump);
        object.add("character_controls", controls);
        return commit(next);
    }

    boolean setCharacterVisual(int id, Game3DCharacterAssets.Asset asset) {
        if (asset == null || !Game3DModelAssets.isAssetId(asset.id())) return false;
        JsonObject next = snapshot();
        JsonObject actor = find(next, id);
        if (actor == null || locked(actor) || !"character".equals(actor.get("shape").getAsString())) return false;
        var style = new JsonObject();
        style.addProperty("asset_id", asset.id());
        actor.add("character_visual", style);
        return commit(next);
    }

    boolean clearCharacterVisual(int id) {
        JsonObject next = snapshot();
        JsonObject actor = find(next, id);
        if (actor == null || locked(actor) || !"character".equals(actor.get("shape").getAsString())
                || !actor.has("character_visual")) return false;
        actor.remove("character_visual");
        return commit(next);
    }

    public boolean updateObject(int id, JsonObject patch) {
        if (patch == null || !UPDATABLE.containsAll(patch.keySet())) return false;
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (object == null || (locked(object) && !patch.keySet().equals(Set.of("locked")))) return false;
        // Overlay widgets are scene-level objects; edits are limited to the visible
        // editor properties instead of silently storing ineffective transforms.
        String shape = object.get("shape").getAsString();
        if (isHudObject(object) && !(isPositionedHud(shape)
                ? Set.of("name", "tags", "active", "visible", "locked", shape)
                : Set.of("name", "active", "visible", "locked")).containsAll(patch.keySet())) return false;
        if ((!"hud_text".equals(shape) && patch.has("hud_text"))
                || (!"hud_bar".equals(shape) && patch.has("hud_bar"))
                || (!"hud_joystick".equals(shape) && patch.has("hud_joystick"))
                || (!"hud_image".equals(shape) && patch.has("hud_image"))) return false;
        if (!isHudObject(object) && patch.has("shape") && patch.get("shape").isJsonPrimitive()
                && isHudShape(patch.get("shape").getAsString())) return false;
        if (patch.has("shape") && (isCamera(object) || isPointLight(object) || isBoxCollider(object) || isTrigger(object) || isSpawnPoint(object) || isPhysicsBox(object) || isWorldText(object) || isEmitter(object) || isTerrain(object)
                || (patch.get("shape").isJsonPrimitive()
                && Set.of("camera", "point_light", "collider_box", "trigger_box", "spawn_point", "physics_box", "world_text", "particles_3d", "terrain").contains(patch.get("shape").getAsString())))) return false;
        if (patch.has("parent_id")) {
            try {
                int parent = (int) integer(patch.get("parent_id"), 0, Integer.MAX_VALUE);
                if (parent != object.get("parent_id").getAsInt() && parent != 0) {
                    JsonObject target = find(next, parent);
                    if (target == null || isHudObject(target) || isCamera(target) || isPointLight(target)
                            || isBoxCollider(target) || isTrigger(target) || isSpawnPoint(target) || isPhysicsBox(target)
                            || locked(target)) return false;
                }
            } catch (IllegalArgumentException failure) {
                return false;
            }
        }
        for (var entry : patch.entrySet()) object.add(entry.getKey(), entry.getValue());
        return commit(next);
    }

    /** Duplicate the complete subtree, preserving local transforms and remapping its internal IDs. */
    public int duplicate(int id) {
        JsonObject next = snapshot();
        JsonObject original = find(next, id);
        if (original == null || isHudObject(original) || isCamera(original) || isPointLight(original)
                || isTrigger(original) || isSpawnPoint(original)) return 0;
        if (isBoxCollider(original) && countShape("collider_box") >= BOX_COLLIDER_LIMIT) return 0;
        if (isPhysicsBox(original) && countShape("physics_box") >= PHYSICS_BOX_LIMIT) return 0;
        if (isEmitter(original) && countShape("particles_3d") >= PARTICLE_EMITTER_LIMIT) return 0;
        int parent = original.get("parent_id").getAsInt();
        if (parent != 0 && locked(find(next, parent))) return 0;
        Set<Integer> branch = branch(next, id);
        long first = next.get("next_id").getAsLong();
        if (first + branch.size() - 1 > Integer.MAX_VALUE) return 0;
        Map<Integer, Integer> ids = new HashMap<>();
        long ordinal = first;
        for (int old : branch) ids.put(old, (int) ordinal++);
        for (int old : branch) {
            JsonObject copy = find(next, old).deepCopy();
            int oldParent = copy.get("parent_id").getAsInt();
            copy.addProperty("id", ids.get(old));
            copy.addProperty("parent_id", ids.getOrDefault(oldParent, oldParent));
            next.getAsJsonArray("objects").add(copy);
        }
        next.addProperty("next_id", ordinal);
        return commit(next) ? (int) first : 0;
    }

    public boolean delete(int id) {
        if (isAssignedSpawnPoint(id)) return false;
        JsonObject next = snapshot();
        if (find(next, id) == null) return false;
        Set<Integer> branch = branch(next, id);
        JsonArray remainder = new JsonArray();
        for (JsonElement entry : next.getAsJsonArray("objects")) {
            JsonObject node = entry.getAsJsonObject();
            if (!branch.contains(node.get("id").getAsInt())) remainder.add(node);
            else if (locked(node)) return false;
        }
        next.add("objects", remainder);
        return commit(next);
    }

    public boolean canUndo() { return !past.isEmpty(); }
    public boolean canRedo() { return !future.isEmpty(); }
    public boolean undo() { return restore(past, future); }
    public boolean redo() { return restore(future, past); }

    /** Project-level scene deletion must not leave Undo/Redo with a broken committed destination. */
    void pruneHistoryForDeletedScene(int deletedId) {
        past.removeIf(entry -> targetsScene(entry.graph(), deletedId));
        future.removeIf(entry -> targetsScene(entry.graph(), deletedId));
    }

    private static boolean targetsScene(JsonObject graph, int targetId) {
        return graph.has("program") && Game3DBlockAstCodec.sceneTargetIds(graph.getAsJsonObject("program")).contains(targetId);
    }

    /** Validate an already-parsed v1-v3 object and import it transactionally. */
    public boolean importLegacy(JsonObject legacy) {
        try {
            if (legacy == null) return false;
            int version = (int) integer(legacy.get("version"), 1, 3);
            Set<String> allowed = switch (version) {
                case 1 -> Set.of("version", "cubes");
                case 2 -> Set.of("version", "cubes", "goal");
                default -> Set.of("version", "cubes", "goal", "shapes", "scripts");
            };
            if (!allowed.containsAll(legacy.keySet())) return false;
            JsonArray cubes = legacy.getAsJsonArray("cubes");
            if (cubes == null || cubes.size() > 64) return false;
            JsonObject shapes = legacy.has("shapes") ? legacy.getAsJsonObject("shapes") : new JsonObject();
            JsonObject next = empty();
            Set<String> occupied = new HashSet<>();
            int id = 1;
            for (JsonElement value : cubes) {
                JsonArray coordinate = value.getAsJsonArray();
                String key = groundCell(coordinate, 8);
                if (!occupied.add(key)) return false;
                String shape = "cube";
                if (shapes.has(key)) {
                    JsonElement type = shapes.get(key);
                    if (!type.isJsonPrimitive() || !type.getAsJsonPrimitive().isString()) return false;
                    shape = type.getAsString();
                    if (!LEGACY_SHAPES.contains(shape)) return false;
                }
                next.getAsJsonArray("objects").add(record(id++, shape, coordinate));
            }
            if (!occupied.containsAll(shapes.keySet())) return false;
            if (version == 2 || legacy.has("goal")) {
                JsonArray goal = legacy.getAsJsonArray("goal");
                if (occupied.contains(groundCell(goal, 5))) return false;
                next.add("goal", goal);
            }
            if (legacy.has("scripts")) next.add("scripts", legacy.get("scripts"));
            next.addProperty("next_id", id);
            return load(next);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private boolean restore(ArrayDeque<HistoryEntry> from, ArrayDeque<HistoryEntry> to) {
        if (from.isEmpty()) return false;
        long next = state.get("next_id").getAsLong();
        push(to, new HistoryEntry(state, floating));
        var entry = from.removeLast();
        state = entry.graph();
        floating = entry.floating();
        if (next > state.get("next_id").getAsLong()) {
            state = state.deepCopy();
            state.addProperty("next_id", next);
        }
        return true;
    }

    private void replace(JsonObject next) {
        replace(next, new JsonObject());
    }

    private void replace(JsonObject next, JsonObject nextFloating) {
        state = next;
        floating = nextFloating;
        past.clear();
        future.clear();
    }

    private boolean commit(JsonObject next) {
        return commit(next, floating);
    }

    private boolean commit(JsonObject next, JsonObject nextFloating) {
        boolean graphChanged = next != state && !next.equals(state);
        if (graphChanged && !valid(next)) return false;
        if (!graphChanged && nextFloating.equals(floating)) return true;
        push(past, new HistoryEntry(state, floating));
        if (graphChanged) state = next.deepCopy();
        floating = nextFloating;
        future.clear();
        return true;
    }

    private static boolean valid(JsonObject scene) {
        try {
            GodotSceneGraphValidator.validate(scene);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static void push(ArrayDeque<HistoryEntry> history, HistoryEntry value) {
        history.addLast(value);
        if (history.size() > HISTORY_LIMIT) history.removeFirst();
    }

    private static JsonObject find(JsonObject in, int id) {
        for (JsonElement entry : in.getAsJsonArray("objects")) {
            JsonObject node = entry.getAsJsonObject();
            if (node.get("id").getAsInt() == id) return node;
        }
        return null;
    }

    private static boolean locked(JsonObject node) { return node.get("locked").getAsBoolean(); }

    private static Set<Integer> branch(JsonObject scene, int id) {
        Set<Integer> result = new LinkedHashSet<>();
        List<Integer> queue = new ArrayList<>();
        queue.add(id);
        result.add(id);
        for (int i = 0; i < queue.size(); i++) {
            for (JsonElement entry : scene.getAsJsonArray("objects")) {
                JsonObject node = entry.getAsJsonObject();
                int child = node.get("id").getAsInt();
                if (node.get("parent_id").getAsInt() == queue.get(i) && result.add(child)) queue.add(child);
            }
        }
        return result;
    }

    private static JsonObject empty() {
        JsonObject result = new JsonObject();
        result.addProperty("version", GodotSceneGraphValidator.VERSION);
        result.addProperty("next_id", 1);
        result.add("objects", new JsonArray());
        result.add("goal", JsonNull.INSTANCE);
        result.add("scripts", new JsonObject());
        return result;
    }

    private static JsonObject record(int id, String shape, JsonArray position) {
        JsonObject result = new JsonObject();
        result.addProperty("id", id);
        result.addProperty("parent_id", 0);
        result.addProperty("shape", shape);
        result.addProperty("name", LABELS.get(shape));
        result.add("tags", new JsonArray());
        result.addProperty("active", true);
        result.addProperty("visible", true);
        result.addProperty("locked", false);
        result.add("position", position);
        result.add("rotation", axes(0, 0, 0));
        result.add("scale", axes(1, 1, 1));
        return result;
    }

    private static boolean xyz(double[] value) { return value != null && value.length == 3; }

    private static JsonArray axes(double... values) {
        JsonArray vector = new JsonArray();
        for (double value : values) vector.add(value);
        return vector;
    }

    private static String groundCell(JsonArray value, int limit) {
        if (value == null || value.size() != 3) throw new IllegalArgumentException();
        return integer(value.get(0), -limit, limit) + "," + integer(value.get(1), 0, 0)
                + "," + integer(value.get(2), -limit, limit);
    }

    private static long integer(JsonElement value, long lower, long upper) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException();
        }
        double number = value.getAsDouble();
        if (!Double.isFinite(number) || number < lower || number > upper || number != Math.floor(number)) {
            throw new IllegalArgumentException();
        }
        return (long) number;
    }

    private static byte[] readBounded(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (bytes.size() + count > GodotSceneGraphValidator.MAX_BYTES) throw new IOException();
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
        }
    }

    private static JsonElement strictRead(JsonReader input, int depth) throws IOException {
        if (depth > 5) throw new IOException();
        return switch (input.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject result = new JsonObject();
                input.beginObject();
                while (input.hasNext()) {
                    String key = input.nextName();
                    if (result.size() >= 64 || result.has(key)) throw new IOException();
                    result.add(key, strictRead(input, depth + 1));
                }
                input.endObject();
                yield result;
            }
            case BEGIN_ARRAY -> {
                JsonArray result = new JsonArray();
                input.beginArray();
                while (input.hasNext()) {
                    if (result.size() >= 64) throw new IOException();
                    result.add(strictRead(input, depth + 1));
                }
                input.endArray();
                yield result;
            }
            case NUMBER -> {
                String number = input.nextString();
                if (number.length() > 128) throw new IOException();
                yield new JsonPrimitive(new BigDecimal(number));
            }
            case STRING -> new JsonPrimitive(input.nextString());
            case BOOLEAN -> new JsonPrimitive(input.nextBoolean());
            case NULL -> { input.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException();
        };
    }
}
