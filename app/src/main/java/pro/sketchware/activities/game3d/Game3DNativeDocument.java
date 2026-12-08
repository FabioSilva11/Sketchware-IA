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
    private static final Map<String, String> LABELS = Map.of(
            "cube", "Cubo", "sphere", "Esfera", "cylinder", "Cilindro", "capsule", "Cápsula",
            "plane", "Plano", "cone", "Cone", "pyramid", "Pirâmide", "torus", "Toro", "platform",
            "Plataforma", "group", "Grupo");
    private static final Set<String> UPDATABLE = Set.of("parent_id", "shape", "name", "tags", "active",
            "visible", "locked", "position", "rotation", "scale");
    private static final Set<String> LEGACY_SHAPES = Set.of("sphere", "cylinder", "platform");

    private JsonObject state = empty();
    private final ArrayDeque<JsonObject> past = new ArrayDeque<>();
    private final ArrayDeque<JsonObject> future = new ArrayDeque<>();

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
        if (!valid(snapshot)) return false;
        replace(snapshot.deepCopy());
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
        return insertObject(shape, LABELS.get(shape), null, x, y, z);
    }

    /** Insert at a caller-chosen local position. The asset store verifies blob availability separately. */
    public int insertModel(String assetId, String name, double x, double y, double z) {
        if (!Game3DModelAssets.isAssetId(assetId)) return 0;
        String finalName = name == null || name.isBlank() ? "Modelo 3D" : name.trim();
        return insertObject("model", finalName, assetId, x, y, z);
    }

    /** Deliberately uses the origin; placement tools should pass an explicit position. */
    public int insertModel(String assetId, String name) {
        return insertModel(assetId, name, 0, 0, 0);
    }

    private int insertObject(String shape, String name, String assetId, double x, double y, double z) {
        JsonObject next = snapshot();
        long id = next.get("next_id").getAsLong();
        if (id > Integer.MAX_VALUE) return 0;
        JsonObject inserted = record((int) id, shape, axes(x, y, z));
        inserted.addProperty("name", name);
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

    public boolean updateObject(int id, JsonObject patch) {
        if (patch == null || !UPDATABLE.containsAll(patch.keySet())) return false;
        JsonObject next = snapshot();
        JsonObject object = find(next, id);
        if (object == null || (locked(object) && !patch.keySet().equals(Set.of("locked")))) return false;
        if (patch.has("parent_id")) {
            try {
                int parent = (int) integer(patch.get("parent_id"), 0, Integer.MAX_VALUE);
                if (parent != object.get("parent_id").getAsInt() && parent != 0) {
                    JsonObject target = find(next, parent);
                    if (target == null || locked(target)) return false;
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
        if (original == null) return 0;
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

    private boolean restore(ArrayDeque<JsonObject> from, ArrayDeque<JsonObject> to) {
        if (from.isEmpty()) return false;
        long next = state.get("next_id").getAsLong();
        push(to, state);
        state = from.removeLast();
        state.addProperty("next_id", Math.max(next, state.get("next_id").getAsLong()));
        return true;
    }

    private void replace(JsonObject next) {
        state = next;
        past.clear();
        future.clear();
    }

    private boolean commit(JsonObject next) {
        if (!valid(next)) return false;
        if (next.equals(state)) return true;
        push(past, state);
        state = next.deepCopy();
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

    private static void push(ArrayDeque<JsonObject> history, JsonObject value) {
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
