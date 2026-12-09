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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

/** Native project collection. Its persisted schema is defined by Godot scene_collection.gd. */
public final class Game3DSceneCollection {
    static final String FORMAT = "sketchware-scene-collection";
    static final int VERSION = 1;
    static final int MAX_SCENES = 32;
    static final int FILE_LIMIT = 8 * 1024 * 1024;
    private static final Set<String> FIELDS = Set.of("format", "version", "next_id", "initial_id", "scenes");
    private static final Set<String> SCENE_FIELDS = Set.of("id", "name", "document");
    private static final long MAX_ID = Integer.MAX_VALUE;
    // Embedded v4 AST JSON depth plus the collection/array/scene wrapper.
    private static final int MAX_JSON_DEPTH = 39;
    private static final int MAX_JSON_ARRAY = 384;

    private JsonObject state = envelope(1, 0, new JsonArray());

    public record SceneSummary(int id, String name) {}

    public JsonObject snapshot() { return state.deepCopy(); }

    public int initialId() { return state.get("initial_id").getAsInt(); }

    public List<SceneSummary> listScenes() {
        List<SceneSummary> list = new ArrayList<>();
        for (JsonElement entry : scenes()) {
            JsonObject scene = entry.getAsJsonObject();
            list.add(new SceneSummary(scene.get("id").getAsInt(), scene.get("name").getAsString()));
        }
        return List.copyOf(list);
    }

    public JsonObject readScene(int id) {
        JsonObject scene = find(id);
        return scene == null ? null : scene.getAsJsonObject("document").deepCopy();
    }

    /** Replace the collection with one detached scene from the former single-document editor. */
    public boolean fromSingle(String requested, Game3DNativeDocument document) {
        String name = cleanName(requested);
        if (document == null || !validName(name)) return false;
        JsonArray items = new JsonArray();
        items.add(scene(1, name, document.snapshot()));
        return load(envelope(2, 1, items));
    }

    /** Matches Godot's empty graph; the native single-document starter keeps its own starter scene. */
    public int create(String name) {
        JsonObject doc = new JsonObject();
        doc.addProperty("version", GodotSceneGraphValidator.VERSION);
        doc.addProperty("next_id", 1);
        doc.add("objects", new JsonArray());
        doc.add("goal", JsonNull.INSTANCE);
        doc.add("scripts", new JsonObject());
        return append(name, doc);
    }

    public int duplicate(int source, String name) {
        JsonObject doc = readScene(source);
        return doc == null ? 0 : append(name, doc);
    }

    public boolean rename(int id, String requested) {
        JsonObject scene = find(id);
        String name = cleanName(requested);
        if (scene == null || !validName(name) || !uniqueName(name, id)) return false;
        scene.addProperty("name", name);
        return true;
    }

    public boolean replaceScene(int id, JsonObject document) {
        JsonObject scene = find(id);
        if (scene == null || !validDocument(document) || !allowsSceneTargets(id, document.getAsJsonObject("program"))) return false;
        scene.add("document", document.deepCopy());
        return true;
    }

    public boolean makeInitial(int id) {
        if (find(id) == null) return false;
        state.addProperty("initial_id", id);
        return true;
    }

    public boolean deleteScene(int id) {
        int index = indexOf(id);
        JsonArray scenes = scenes();
        if (index < 0 || scenes.size() <= 1 || hasInboundSceneReferences(id)) return false;
        scenes.remove(index);
        if (initialId() == id) state.addProperty("initial_id", scenes.get(0).getAsJsonObject().get("id").getAsInt());
        return true;
    }

    boolean allowsSceneTargets(int origin, JsonObject program) {
        return find(origin) != null && validSceneTargets(origin, program, id -> find(id) != null);
    }

    boolean hasInboundSceneReferences(int destination) {
        for (JsonElement item : scenes()) {
            JsonObject scene = item.getAsJsonObject();
            if (scene.get("id").getAsInt() == destination) continue;
            var program = scene.getAsJsonObject("document").getAsJsonObject("program");
            if (program != null && Game3DBlockAstCodec.sceneTargetIds(program).contains(destination)) return true;
        }
        return false;
    }

    private static boolean validSceneTargets(int origin, JsonObject program, IntPredicate exists) {
        if (program == null) return true;
        for (int destination : Game3DBlockAstCodec.sceneTargetIds(program)) {
            if (destination == origin || !exists.test(destination)) return false;
        }
        return true;
    }

    /** Validate every nested scene before publishing any changes. */
    public boolean load(JsonObject snapshot) {
        try {
            if (snapshot == null || !snapshot.keySet().equals(FIELDS) || !FORMAT.equals(text(snapshot.get("format")))) {
                return false;
            }
            integer(snapshot.get("version"), VERSION, VERSION);
            long nextId = integer(snapshot.get("next_id"), 2, MAX_ID + 1);
            int initial = (int) integer(snapshot.get("initial_id"), 1, nextId - 1);
            JsonArray input = snapshot.getAsJsonArray("scenes");
            if (input.size() < 1 || input.size() > MAX_SCENES) return false;
            var ids = new HashSet<Integer>();
            var names = new HashSet<String>();
            var scenes = new JsonArray();
            for (JsonElement entry : input) {
                JsonObject scene = entry.getAsJsonObject();
                if (!scene.keySet().equals(SCENE_FIELDS)) return false;
                int id = (int) integer(scene.get("id"), 1, nextId - 1);
                String name = text(scene.get("name"));
                if (!ids.add(id) || !validName(name) || !names.add(fold(name))) return false;
                JsonObject doc = scene.getAsJsonObject("document");
                if (!validDocument(doc)) return false;
                scenes.add(scene(id, name, doc.deepCopy()));
            }
            if (!ids.contains(initial)) return false;
            for (JsonElement entry : scenes) {
                JsonObject scene = entry.getAsJsonObject();
                if (!validSceneTargets(scene.get("id").getAsInt(),
                        scene.getAsJsonObject("document").getAsJsonObject("program"), ids::contains)) return false;
            }
            state = envelope(nextId, initial, scenes);
            return true;
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    public boolean open(Path path) {
        try {
            return load(readObjectFile(path, FILE_LIMIT, MAX_JSON_DEPTH));
        } catch (IOException | RuntimeException malformed) {
            return false;
        }
    }

    public boolean save(Path path) {
        try {
            if (scenes().isEmpty()) return false;
            writeObjectFile(path, state, FILE_LIMIT);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    static JsonObject readObjectFile(Path path, int byteLimit, int depthLimit) throws IOException {
        try (JsonReader input = new JsonReader(new InputStreamReader(new ByteArrayInputStream(readBounded(path, byteLimit)),
                StandardCharsets.UTF_8.newDecoder()))) {
            input.setStrictness(Strictness.STRICT);
            JsonElement content = read(input, 1, depthLimit);
            if (!content.isJsonObject() || input.peek() != JsonToken.END_DOCUMENT) throw new IOException();
            return content.getAsJsonObject();
        }
    }

    static void writeObjectFile(Path path, JsonObject object, int byteLimit) throws IOException {
        if (path == null) throw new IOException();
        Path destination = path.toAbsolutePath();
        if (Files.isSymbolicLink(destination)) throw new IOException();
        ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(object.toString()));
        if (bytes.remaining() > byteLimit) throw new IOException();
        Path temp = Files.createTempFile(destination.getParent(), "scenes3d-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private int append(String requested, JsonObject doc) {
        long id = state.get("next_id").getAsLong();
        String name = cleanName(requested);
        JsonArray scenes = scenes();
        if (id > MAX_ID || scenes.size() >= MAX_SCENES || !validName(name) || !uniqueName(name, 0)) return 0;
        scenes.add(scene((int) id, name, doc));
        state.addProperty("next_id", id + 1);
        if (initialId() == 0) state.addProperty("initial_id", id);
        return (int) id;
    }

    private JsonArray scenes() { return state.getAsJsonArray("scenes"); }

    private int indexOf(int id) {
        JsonArray scenes = scenes();
        for (int i = 0; i < scenes.size(); i++) {
            if (scenes.get(i).getAsJsonObject().get("id").getAsInt() == id) return i;
        }
        return -1;
    }

    private JsonObject find(int id) {
        int index = indexOf(id);
        return index < 0 ? null : scenes().get(index).getAsJsonObject();
    }

    private boolean uniqueName(String name, int except) {
        String folded = fold(name);
        for (SceneSummary scene : listScenes()) {
            if (scene.id() != except && fold(scene.name()).equals(folded)) return false;
        }
        return true;
    }

    private static boolean validDocument(JsonObject document) {
        try {
            GodotSceneGraphValidator.validate(document);
            return true;
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    private static String cleanName(String requested) { return requested == null ? "" : requested.trim(); }

    private static boolean validName(String name) {
        return !name.isEmpty() && name.equals(name.trim()) && name.codePointCount(0, name.length()) <= 64
                && name.codePoints().noneMatch(code -> code < 32 || code == 127 || isSurrogate(code));
    }

    private static boolean isSurrogate(int code) { return code >= 0xd800 && code <= 0xdfff; }

    private static String fold(String name) {
        StringBuilder result = new StringBuilder();
        name.codePoints().forEach(code -> result.appendCodePoint(Character.toLowerCase(code)));
        return result.toString();
    }

    private static JsonObject envelope(long next, int initial, JsonArray scenes) {
        JsonObject result = new JsonObject();
        result.addProperty("format", FORMAT);
        result.addProperty("version", VERSION);
        result.addProperty("next_id", next);
        result.addProperty("initial_id", initial);
        result.add("scenes", scenes);
        return result;
    }

    private static JsonObject scene(int id, String name, JsonObject document) {
        JsonObject scene = new JsonObject();
        scene.addProperty("id", id);
        scene.addProperty("name", name);
        scene.add("document", document);
        return scene;
    }

    private static long integer(JsonElement value, long min, long max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException();
        }
        double number = value.getAsDouble();
        if (!Double.isFinite(number) || number < min || number > max || number != Math.floor(number)) {
            throw new IllegalArgumentException();
        }
        return (long) number;
    }

    private static String text(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException();
        }
        return value.getAsString();
    }

    private static byte[] readBounded(Path path, int byteLimit) throws IOException {
        if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (bytes.size() + count > byteLimit) throw new IOException();
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
        }
    }

    // Strict duplicate-key rejection before Gson trees can overwrite duplicate properties.
    private static JsonElement read(JsonReader input, int depth, int depthLimit) throws IOException {
        if (depth > depthLimit) throw new IOException();
        return switch (input.peek()) {
            case BEGIN_OBJECT -> {
                var object = new JsonObject();
                input.beginObject();
                while (input.hasNext()) {
                    String name = input.nextName();
                    if (object.size() >= 16 || object.has(name)) throw new IOException();
                    object.add(name, read(input, depth + 1, depthLimit));
                }
                input.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray();
                input.beginArray();
                while (input.hasNext()) {
                    if (array.size() >= MAX_JSON_ARRAY) throw new IOException();
                    array.add(read(input, depth + 1, depthLimit));
                }
                input.endArray();
                yield array;
            }
            case NUMBER -> {
                String value = input.nextString();
                if (value.length() > 128) throw new IOException();
                yield new JsonPrimitive(new BigDecimal(value));
            }
            case STRING -> {
                String text = input.nextString();
                if (text.codePoints().anyMatch(Game3DSceneCollection::isSurrogate)) throw new IOException();
                yield new JsonPrimitive(text);
            }
            case BOOLEAN -> new JsonPrimitive(input.nextBoolean());
            case NULL -> { input.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException();
        };
    }
}
