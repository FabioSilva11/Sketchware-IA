package pro.sketchware.activities.game3d;

import org.godotengine.godot.Godot;
import org.godotengine.godot.plugin.GodotPlugin;
import org.godotengine.godot.plugin.SignalInfo;
import org.godotengine.godot.plugin.UsedByGodot;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Narrow bridge: Android owns the editor and authoritative document; Godot only renders or plays it. */
final class Game3DViewportBridge extends GodotPlugin {
    static final String NAME = "Sketchware3DViewport";
    private static final int MAX_DOCUMENT = 1024 * 1024;
    private static final SignalInfo DOCUMENT = new SignalInfo("document_changed", String.class, Integer.class, String.class, Integer.class);
    private static final SignalInfo COMMAND = new SignalInfo("viewport_command", String.class, String.class);
    private static final Set<String> COMMANDS = Set.of("arm", "drop", "view", "focus", "grid", "preview", "move", "scale", "navigation_lock");

    interface Listener {
        void viewportReady();
        void objectSelected(int id);
        void placementRequested(String coordinatesJson);
        void previewChanged(boolean active);
        void moveRequested(String documentId, int revision, int id, String coordinatesJson);
        void scaleRequested(String documentId, int revision, int id, String coordinatesJson);
    }

    private record Frame(String json, int selection, String documentId, int revision) { }

    private final Game3DModelAssets models;
    private final AtomicInteger revisions = new AtomicInteger();
    private volatile Frame current = new Frame("", 0, "", 0);
    private volatile Listener listener;
    private volatile boolean ready;

    private final Game3DHudImageAssets images;
    private final Game3DCharacterAssets characters;

    Game3DViewportBridge(Godot godot, Game3DModelAssets models) {
        this(godot, models, null);
    }

    Game3DViewportBridge(Godot godot, Game3DModelAssets models, Game3DHudImageAssets images) {
        this(godot, models, images, null);
    }

    Game3DViewportBridge(Godot godot, Game3DModelAssets models, Game3DHudImageAssets images,
                         Game3DCharacterAssets characters) {
        super(godot);
        this.models = models;
        this.images = images;
        this.characters = characters;
    }

    @UsedByGodot public byte[] image_bytes(String id, String format) {
        return Game3DHudImageAssets.renderBytes(images, id, format);
    }

    @UsedByGodot public byte[] character_bytes(String id) {
        return Game3DCharacterAssets.renderBytes(characters, id);
    }

    @UsedByGodot public byte[] model_bytes(String id) { return Game3DModelAssets.renderBytes(models, id); }

    @Override public String getPluginName() { return NAME; }
    @Override public Set<SignalInfo> getPluginSignals() { return Set.of(DOCUMENT, COMMAND); }

    void setListener(Listener next) {
        listener = next;
        if (ready && next != null) next.viewportReady();
    }

    void publish(String json, int selection, String documentId) {
        if (json == null || json.length() > MAX_DOCUMENT || selection < 0
                || documentId == null || documentId.isEmpty() || documentId.length() > 80) return;
        // Only Android owns editable source. Godot receives the geometry projection;
        // the dedicated preview uses GameSourceProject3d.runtimeScene instead.
        if (json.contains("\"add_source\"")) {
            var geometry = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            if (Game3DBlockAstCodec.hasAuthoringBlock(geometry)) {
                geometry.remove("program");
                json = geometry.toString();
            }
        }
        Frame frame = new Frame(json, selection, documentId, revisions.incrementAndGet());
        current = frame;
        if (ready) emitDocument(frame);
    }

    private void emitDocument(Frame frame) {
        emitSignal(DOCUMENT, frame.json, frame.selection, frame.documentId, frame.revision);
    }

    boolean matches(String documentId, int revision, int id) {
        Frame frame = current;
        return id > 0 && id == frame.selection && revision == frame.revision
                && frame.documentId.equals(documentId);
    }

    void command(String action, String value) {
        if (ready && COMMANDS.contains(action) && value != null && value.length() <= 160) {
            emitSignal(COMMAND, action, value);
        }
    }

    @UsedByGodot public void viewport_ready() {
        ready = true;
        Frame frame = current;
        if (!frame.json.isEmpty()) emitDocument(frame);
        runOnUiThread(() -> {
            Listener callback = listener;
            if (callback != null) callback.viewportReady();
        });
    }

    @UsedByGodot public void object_selected(int id) {
        if (id < 0) return;
        runOnUiThread(() -> {
            Listener callback = listener;
            if (callback != null) callback.objectSelected(id);
        });
    }

    @UsedByGodot public void placement_requested(String coordinates) {
        if (coordinates == null || coordinates.length() > 160) return;
        runOnUiThread(() -> {
            Listener callback = listener;
            if (callback != null) callback.placementRequested(coordinates);
        });
    }

    @UsedByGodot public void move_requested(String documentId, int revision, int id, String coordinates) {
        requestTransform(documentId, revision, id, coordinates, false);
    }

    @UsedByGodot public void scale_requested(String documentId, int revision, int id, String coordinates) {
        requestTransform(documentId, revision, id, coordinates, true);
    }

    private void requestTransform(String documentId, int revision, int id, String coordinates, boolean scale) {
        Listener target = listener;
        if (!ready || target == null || coordinates == null || coordinates.length() > 160
                || !matches(documentId, revision, id)) return;
        runOnUiThread(() -> {
            // The editor may have selected, switched scene, entered preview or detached
            // after Godot sent this callback but before Android got the UI thread.
            if (ready && listener == target && matches(documentId, revision, id)) {
                if (scale) target.scaleRequested(documentId, revision, id, coordinates);
                else target.moveRequested(documentId, revision, id, coordinates);
            }
        });
    }

    @UsedByGodot public void preview_changed(boolean active) {
        runOnUiThread(() -> {
            Listener callback = listener;
            if (callback != null) callback.previewChanged(active);
        });
    }

    @Override public void onMainDestroy() {
        ready = false;
        listener = null;
    }
}
