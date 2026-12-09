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
    private final TreeMap<Integer, JsonObject> floating = new TreeMap<>();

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
            var version = object.get("version");
            if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()) {
                throw new IOException();
            }
            boolean carriesFloating = "2".equals(version.getAsString());
            if ((!carriesFloating && !"1".equals(version.getAsString()))
                    || !object.keySet().equals(carriesFloating
                    ? Set.of("format", "version", "collection", "source_code", "floating_blocks")
                    : Set.of("format", "version", "collection", "source_code"))) throw new IOException();
            JsonObject canonical = object.getAsJsonObject("collection");
            checkCanonicalSize(canonical);
            var project = fromCollection(canonical);
            for (var entry : object.getAsJsonArray("source_code")) {
                var stored = requireEntry(entry);
                int id = storedSceneId(stored);
                if (project.readScene(id) == null || project.source.containsKey(id)) throw new IOException();
                var events = stored.getAsJsonObject("events");
                if (events.isEmpty() || !GameSource3d.EVENTS.containsAll(events.keySet())) throw new IOException();
                for (var event : events.entrySet()) GameSource3d.checkSource(string(event.getValue()));
                project.source.put(id, events.deepCopy());
            }
            if (carriesFloating) {
                for (var entry : object.getAsJsonArray("floating_blocks")) {
                    var stored = requireEntry(entry);
                    int id = storedSceneId(stored);
                    var events = stored.getAsJsonObject("events");
                    if (project.floating.containsKey(id) || events.isEmpty()) throw new IOException();
                    for (var event : events.entrySet()) {
                        var islands = event.getValue().getAsJsonArray();
                        if (islands.isEmpty()) throw new IOException();
                        project.writeFloating(id, event.getKey(), islands);
                    }
                }
            }
            return project;
        } catch (RuntimeException invalid) {
            throw new IOException("Arquivo de cenas 3D inválido.", invalid);
        }
    }

    private static JsonObject requireEntry(JsonElement entry) throws IOException {
        if (!entry.isJsonObject() || !entry.getAsJsonObject().keySet().equals(Set.of("scene_id", "events"))) {
            throw new IOException();
        }
        return entry.getAsJsonObject();
    }

    private static int storedSceneId(JsonObject stored) throws IOException {
        var id = stored.get("scene_id");
        if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isNumber()
                || !id.getAsString().matches("[1-9][0-9]{0,9}")) throw new IOException();
        return Integer.parseInt(id.getAsString());
    }

    void save(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) open(path);
        var canonical = visualCollection();
        checkCanonicalSize(canonical);
        if (source.isEmpty() && floating.isEmpty()) {
            Game3DSceneCollection.writeObjectFile(path, canonical, Game3DSceneCollection.FILE_LIMIT);
            return;
        }
        var stored = new JsonObject();
        stored.addProperty("format", FORMAT);
        stored.addProperty("version", floating.isEmpty() ? 1 : 2);
        stored.add("collection", canonical);
        stored.add("source_code", storedEvents(source));
        if (!floating.isEmpty()) stored.add("floating_blocks", storedEvents(floating));
        Game3DSceneCollection.writeObjectFile(path, stored, AUTHORING_LIMIT);
    }

    private static JsonArray storedEvents(TreeMap<Integer, JsonObject> eventsByScene) {
        var entries = new JsonArray();
        for (var item : eventsByScene.entrySet()) {
            var entry = new JsonObject();
            entry.addProperty("scene_id", item.getKey());
            entry.add("events", item.getValue().deepCopy());
            entries.add(entry);
        }
        return entries;
    }

    GameSourceProject3d copy() {
        var draft = fromCollection(visualCollection());
        source.forEach((id, events) -> draft.source.put(id, events.deepCopy()));
        floating.forEach((id, events) -> draft.floating.put(id, events.deepCopy()));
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
    boolean allowsSceneTargets(int id, JsonObject program) { return collection.allowsSceneTargets(id, program); }
    boolean hasInboundSceneReferences(int id) { return collection.hasInboundSceneReferences(id); }

    int duplicateScene(int id, String name) {
        int added = collection.duplicate(id, name);
        if (added != 0 && source.containsKey(id)) source.put(added, source.get(id).deepCopy());
        if (added != 0 && floating.containsKey(id)) floating.put(added, floating.get(id).deepCopy());
        return added;
    }
    boolean deleteScene(int id) {
        if (!collection.deleteScene(id)) return false;
        source.remove(id);
        floating.remove(id);
        return true;
    }

    JsonObject readFloatingScene(int id) {
        var events = floating.get(id);
        return events == null ? new JsonObject() : events.deepCopy();
    }

    boolean matchesFloating(int id, Game3DNativeDocument document) {
        return document.matchesFloating(floating.get(id));
    }

    boolean replaceEditorScene(int id, JsonObject graph, JsonObject islandsByEvent) {
        if (!Game3DNativeDocument.validFloatingScene(islandsByEvent)) return false;
        if (!collection.replaceScene(id, graph)) return false;
        if (islandsByEvent.isEmpty()) floating.remove(id);
        else floating.put(id, islandsByEvent.deepCopy());
        return true;
    }

    JsonArray readFloating(int id, String event) {
        var events = floating.get(id);
        return events != null && events.has(event) ? events.getAsJsonArray(event).deepCopy() : new JsonArray();
    }

    void writeFloating(int id, String event, JsonArray islands) {
        requireScene(id);
        if (Game3DBlockCatalog.findEvent(event) == null || islands == null) {
            throw new IllegalArgumentException("Rascunho de blocos inválido.");
        }
        Game3DFloatingBlocksCodec.validate(islands);
        if (islands.isEmpty()) {
            var events = floating.get(id);
            if (events == null) return;
            events.remove(event);
            if (events.isEmpty()) floating.remove(id);
        } else {
            floating.computeIfAbsent(id, ignored -> new JsonObject()).add(event, islands.deepCopy());
        }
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
