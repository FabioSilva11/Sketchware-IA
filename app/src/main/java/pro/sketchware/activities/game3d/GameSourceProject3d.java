package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/** Separates editable source from the canonical scene collection and its runtime projection. */
final class GameSourceProject3d {
    private static final String FORMAT = "sketchware-3d-authoring";
    private static final int AUTHORING_LIMIT = 12 * 1024 * 1024;
    private final Game3DSceneCollection collection;
    private final TreeMap<Integer, JsonObject> source = new TreeMap<>();

    private GameSourceProject3d(Game3DSceneCollection collection) { this.collection = collection; }

    static GameSourceProject3d fromCollection(JsonObject canonical) {
        var collection = new Game3DSceneCollection();
        if (!collection.load(canonical)) throw new IllegalArgumentException("Cenas 3D inválidas.");
        return new GameSourceProject3d(collection);
    }

    static GameSourceProject3d open(Path path) throws IOException {
        try {
            var object = Game3DSceneCollection.readObjectFile(path, AUTHORING_LIMIT, 40);
            if (!FORMAT.equals(string(object.get("format")))) {
                checkCanonicalSize(object);
                return fromCollection(object);
            }
            if (!object.keySet().equals(Set.of("format", "version", "collection", "source_code"))
                    || !object.get("version").isJsonPrimitive() || !object.getAsJsonPrimitive("version").isNumber()
                    || !"1".equals(object.get("version").getAsString())) throw new IOException();
            JsonObject canonical = object.getAsJsonObject("collection");
            checkCanonicalSize(canonical);
            var project = fromCollection(canonical);
            for (var entry : object.getAsJsonArray("source_code")) {
                if (!entry.isJsonObject() || !entry.getAsJsonObject().keySet().equals(Set.of("scene_id", "events"))) {
                    throw new IOException();
                }
                var stored = entry.getAsJsonObject();
                var idValue = stored.get("scene_id");
                if (!idValue.isJsonPrimitive() || !idValue.getAsJsonPrimitive().isNumber()
                        || !idValue.getAsString().matches("[1-9][0-9]{0,9}")) throw new IOException();
                int id = Integer.parseInt(idValue.getAsString());
                if (project.readScene(id) == null || project.source.containsKey(id)) throw new IOException();
                var events = stored.getAsJsonObject("events");
                if (events.isEmpty() || !GameSource3d.EVENTS.containsAll(events.keySet())) throw new IOException();
                for (var event : events.entrySet()) GameSource3d.checkSource(string(event.getValue()));
                project.source.put(id, events.deepCopy());
            }
            return project;
        } catch (RuntimeException invalid) {
            throw new IOException("Arquivo de cenas 3D inválido.", invalid);
        }
    }

    void save(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) open(path);
        var canonical = visualCollection();
        checkCanonicalSize(canonical);
        if (source.isEmpty()) {
            Game3DSceneCollection.writeObjectFile(path, canonical, Game3DSceneCollection.FILE_LIMIT);
            return;
        }
        var stored = new JsonObject();
        stored.addProperty("format", FORMAT);
        stored.addProperty("version", 1);
        stored.add("collection", canonical);
        var entries = new JsonArray();
        for (var item : source.entrySet()) {
            var entry = new JsonObject();
            entry.addProperty("scene_id", item.getKey());
            entry.add("events", item.getValue().deepCopy());
            entries.add(entry);
        }
        stored.add("source_code", entries);
        Game3DSceneCollection.writeObjectFile(path, stored, AUTHORING_LIMIT);
    }

    GameSourceProject3d copy() {
        var draft = fromCollection(visualCollection());
        source.forEach((id, events) -> draft.source.put(id, events.deepCopy()));
        return draft;
    }
    JsonObject visualCollection() { return collection.snapshot(); }
    List<Game3DSceneCollection.SceneSummary> listScenes() { return collection.listScenes(); }
    JsonObject readScene(int id) { return collection.readScene(id); }
    int initialId() { return collection.initialId(); }
    boolean replaceScene(int id, JsonObject document) { return collection.replaceScene(id, document); }
    int createScene(String name) { return collection.create(name); }
    boolean renameScene(int id, String name) { return collection.rename(id, name); }
    boolean makeInitial(int id) { return collection.makeInitial(id); }

    int duplicateScene(int id, String name) {
        int added = collection.duplicate(id, name);
        if (added != 0 && source.containsKey(id)) source.put(added, source.get(id).deepCopy());
        return added;
    }
    boolean deleteScene(int id) {
        if (!collection.deleteScene(id)) return false;
        source.remove(id);
        return true;
    }

    boolean hasLegacySource() { return !source.isEmpty(); }

    String readSource(int id, String event) {
        var events = source.get(id);
        return events != null && events.has(event) ? string(events.get(event)) : "";
    }

    void writeSource(int id, String event, String raw) {
        var scene = requireScene(id);
        // Validate only the edited event so a deleted object's old reference in another event can still be repaired.
        GameSource3d.compose(scene, event, raw);
        if (raw.isEmpty()) {
            var existing = source.get(id);
            if (existing != null) {
                existing.remove(event);
                if (existing.isEmpty()) source.remove(id);
            }
        } else {
            source.computeIfAbsent(id, ignored -> new JsonObject()).addProperty(event, raw);
        }
    }

    JsonObject runtimeScene(int id) {
        JsonObject scene;
        try {
            scene = GameSource3d.lower(requireScene(id));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(sceneTitle(id) + " / " + invalid.getMessage(), invalid);
        }
        for (String event : GameSource3d.EVENTS) {
            if (readSource(id, event).isEmpty()) continue;
            try {
                scene = GameSource3d.compose(scene, event, readSource(id, event));
            } catch (IllegalArgumentException invalid) {
                String label = Game3DBlockCatalog.findEvent(event).title();
                throw new IllegalArgumentException(sceneTitle(id) + " / " + label + ": " + invalid.getMessage(), invalid);
            }
        }
        return scene;
    }

    JsonObject runtimeCollection() {
        var runtime = fromCollection(visualCollection());
        for (var entry : listScenes()) {
            int id = entry.id();
            if (!source.containsKey(id) && !Game3DBlockAstCodec.hasAuthoringBlock(requireScene(id))) continue;
            if (!runtime.replaceScene(id, runtimeScene(id))) throw new IllegalArgumentException("Cena 3D inválida.");
        }
        return runtime.visualCollection();
    }

    private String sceneTitle(int id) {
        return listScenes().stream().filter(item -> item.id() == id)
                .findFirst().map(Game3DSceneCollection.SceneSummary::name).orElse("#" + id);
    }

    private JsonObject requireScene(int id) {
        var scene = readScene(id);
        if (scene == null) throw new IllegalArgumentException("Cena não encontrada.");
        return scene;
    }

    private static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Texto inválido.");
        }
        return value.getAsString();
    }

    private static void checkCanonicalSize(JsonObject canonical) throws IOException {
        if (canonical.toString().getBytes(StandardCharsets.UTF_8).length > Game3DSceneCollection.FILE_LIMIT) {
            throw new IOException("Coleção de cenas muito grande.");
        }
    }
}
