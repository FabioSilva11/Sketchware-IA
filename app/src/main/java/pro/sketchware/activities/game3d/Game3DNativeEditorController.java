package pro.sketchware.activities.game3d;

import android.graphics.Typeface;
import android.text.InputType;
import android.view.DragEvent;
import android.os.Build;
import android.widget.PopupMenu;
import android.view.View;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textview.MaterialTextView;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import pro.sketchware.R;
import pro.sketchware.activities.game.ui.GamePaletteView;

/** Native Android workbench for an authoritative local scene and a renderer-only Godot surface. */
final class Game3DNativeEditorController implements Game3DViewportBridge.Listener {
    private static final String[] FIELDS = {"position", "rotation", "scale"};
    private static final String[] FIELD_LABELS = {"Posição", "Rotação (°)", "Escala"};
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final Map<String, String> SHAPES = new LinkedHashMap<>();
    static {
        for (GamePaletteView.PaletteEntry entry : Game3DPaletteCatalog.entries()) {
            SHAPES.put(entry.type, entry.label);
        }
    }

    private final Game3DEditorActivity activity;
    private final Game3DNativeDocument document;
    private final Path savePath;
    private final Game3DViewportBridge bridge;
    private final boolean readOnly;
    private TabLayout tabs;
    private View root, designPage, eventPage, objectPage;
    private View paletteScroll, railScroll, stage;
    private Game3DNativeHudOverlay hudOverlay;
    private LinearLayout dock, palette, rail, objects, eventRows;
    private MaterialButton play, canvasTools;
    private View sceneSelector;
    private TextView sceneLabel;
    private GamePaletteView sharedPalette;
    private MenuItem topUndo, topRedo, topSave, topPreview;
    private Game3DNativeQuickProperties quickProperties;
    private TabLayout.OnTabSelectedListener tabListener;
    private boolean mounted, ready, playing, previewRequest, fullscreen;
    private boolean paletteOpen = true, grid = true;
    private boolean moveMode, resizeMode, moveSnap = true;
    private boolean cameraLocked;
    private String documentId = UUID.randomUUID().toString();
    private long editRevision;
    private String viewportMoveMode;
    private boolean propertiesOpen, propertiesShown;
    private int selected, tab;
    private String armedShape;
    private Game3DModelAssets.Asset armedModel;
    private Game3DHudImageAssets.Asset armedHudImage;
    private boolean waitingDrop;
    private long gestureEpoch;
    private boolean initializing;

    Game3DNativeEditorController(Game3DEditorActivity activity, Game3DNativeDocument document,
                                 Path savePath, Game3DViewportBridge bridge) {
        this(activity, document, savePath, bridge, false);
    }

    Game3DNativeEditorController(Game3DEditorActivity activity, Game3DNativeDocument document,
                                 Path savePath, Game3DViewportBridge bridge, boolean readOnly) {
        this.activity = activity;
        this.document = document;
        this.savePath = savePath;
        this.bridge = bridge;
        this.readOnly = readOnly;
    }

    void mount() {
        if (mounted) return;
        mounted = true;
        initializing = true;
        root = activity.findViewById(R.id.game3d_native_root);
        tabs = activity.findViewById(R.id.game3d_native_tabs);
        designPage = activity.findViewById(R.id.game3d_native_design_page);
        eventPage = activity.findViewById(R.id.game3d_native_events_page);
        objectPage = activity.findViewById(R.id.game3d_native_objects_page);
        paletteScroll = activity.findViewById(R.id.game3d_native_palette_scroll);
        railScroll = activity.findViewById(R.id.game3d_native_quick_scroll);
        stage = activity.findViewById(R.id.game3d_native_stage);
        hudOverlay = activity.findViewById(R.id.game3d_native_hud_overlay);
        hudOverlay.setImageStore(activity.hudImages());
        hudOverlay.setCallbacks(new Game3DNativeHudOverlay.Callbacks() {
            @Override public void select(int id) { Game3DNativeEditorController.this.select(id); }
            @Override public void place(int x, int y) { placeHudWidget(armedShape, x, y); }
            @Override public void move(int id, int x, int y) { moveHudWidget(id, x, y); }
        });
        palette = activity.findViewById(R.id.game3d_native_palette_items);
        rail = activity.findViewById(R.id.game3d_native_quick_items);
        objects = activity.findViewById(R.id.game3d_native_object_items);
        eventRows = activity.findViewById(R.id.game3d_native_event_items);
        dock = activity.findViewById(R.id.game3d_native_dock_bar);
        sceneSelector = activity.findViewById(R.id.game3d_scene_selector);
        sceneLabel = activity.findViewById(R.id.game3d_scene_label);
        sceneSelector.setOnClickListener(view -> activity.openScenePicker());
        sceneLabel.setText(activity.currentSceneTitle());

        tabs.addTab(tabs.newTab().setText("Design"));
        tabs.addTab(tabs.newTab().setText("Eventos"));
        tabs.addTab(tabs.newTab().setText("Objetos"));
        tabListener = new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab next) {
                tab = next.getPosition();
                clearPlacement();
                if (tab == 2) renderObjects();
                if (tab == 1) renderEvents();
                sync();
            }
            @Override public void onTabUnselected(TabLayout.Tab ignored) { }
            @Override public void onTabReselected(TabLayout.Tab ignored) { }
        };
        tabs.addOnTabSelectedListener(tabListener);
        var toolbar = (com.google.android.material.appbar.MaterialToolbar) activity.findViewById(R.id.game_3d_toolbar);
        topUndo = toolbar.getMenu().findItem(R.id.menu_view_undo);
        topRedo = toolbar.getMenu().findItem(R.id.menu_view_redo);
        topSave = toolbar.getMenu().findItem(R.id.design_option_menu_title_save_project);
        topPreview = toolbar.getMenu().findItem(R.id.game_option_menu_preview);
        canvasTools = sketchwareTool(dock, R.drawable.ic_mtrl_blueprint,
                activity.getString(R.string.design_canvas_tools), () -> {});
        canvasTools.setOnClickListener(this::showCanvasToolsPopup);
        play = command(dock, "Testar", activity::requestImmersivePreview);
        play.setIconResource(R.drawable.ic_mtrl_run);

        sharedPalette = new GamePaletteView(activity);
        sharedPalette.setSections(Game3DPaletteCatalog.sections());
        sharedPalette.setPaletteListener(this::arm);
        palette.addView(sharedPalette, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        quickProperties = Game3DNativeQuickProperties.mount(rail, new Game3DNativeQuickProperties.Callbacks() {
            @Override public List<JsonObject> objects() { return document.objects(); }
            @Override public int cameraPreviewId() { return document.cameraPreviewId(); }
            @Override public void selectObject(int id) { select(id); }
            @Override public String sceneTitle() { return activity.currentSceneTitle(); }
            @Override public boolean supportsEvent(int id, String event) { return id == 0 && !readOnly; }
            @Override public void openEvent(int id, String event) { if (id == 0) activity.openBlocks(event); }
            @Override public void inspect(int id, Game3DNativeQuickProperties.Field field) {
                showPropertyDialog(id, field);
            }
            @Override public void focusObject(int id) {
                select(id);
                if (selected == id && ready) {
                    if (cameraLocked) message("Destrave a câmera de edição para centralizar.");
                    else bridge.command("focus", "");
                }
            }
            @Override public boolean canDuplicate(int id) { return editableObject(id) && !isCharacter(document.getObject(id))
                    && !Game3DNativeDocument.isHudObject(document.getObject(id))
                    && !Game3DNativeDocument.isCamera(document.getObject(id))
                    && !Game3DNativeDocument.isPointLight(document.getObject(id))
                    && !Game3DNativeDocument.isTrigger(document.getObject(id))
                    && !Game3DNativeDocument.isSpawnPoint(document.getObject(id))
                    && (!Game3DNativeDocument.isBoxCollider(document.getObject(id))
                    || document.countShape("collider_box") < Game3DNativeDocument.BOX_COLLIDER_LIMIT)
                    && (!Game3DNativeDocument.isPhysicsBox(document.getObject(id))
                    || document.countShape("physics_box") < Game3DNativeDocument.PHYSICS_BOX_LIMIT)
                    && (!Game3DNativeDocument.isEmitter(document.getObject(id))
                    || document.countShape("particles_3d") < Game3DNativeDocument.PARTICLE_EMITTER_LIMIT); }
            @Override public boolean canDelete(int id) { return editableObject(id); }
            @Override public void duplicate(int id) {
                select(id);
                if (selected == id) {
                    int copied = document.duplicate(id);
                    if (copied != 0) { selected = copied; changed(); }
                }
            }
            @Override public void delete(int id) {
                select(id);
                if (selected == id) confirmDelete();
            }
        });
        renderEvents();
        stage.setOnDragListener(this::handleStageDrag);
        renderProperties();
        initializing = false;
        publish();
        bridge.setListener(this);
        sync();
    }

    boolean handleToolbarAction(int id) {
        if (!mounted) return false;
        boolean preview = playing || previewRequest;
        if (id == R.id.game_option_menu_preview) {
            activity.requestImmersivePreview();
            return true;
        }
        if (preview) return false;
        if (id == R.id.menu_view_undo) history(true);
        else if (id == R.id.menu_view_redo) history(false);
        else if (id == R.id.design_option_menu_title_save_project) save();
        else return false;
        return true;
    }

    boolean beforeOpeningBlocks() {
        return mounted && !readOnly && !playing && !previewRequest;
    }

    void blockProgramChanged() {
        if (!mounted) return;
        renderEvents();
        changed();
    }

    private void renderEvents() {
        if (eventRows == null) return;
        String buttonName = null, triggerName = null;
        for (JsonObject object : document.objects()) {
            if ("hud_button".equals(object.get("shape").getAsString())) buttonName = object.get("name").getAsString();
            if ("trigger_box".equals(object.get("shape").getAsString())) triggerName = object.get("name").getAsString();
        }
        Game3DNativeEventsPane.render(eventRows, activity.currentSceneTitle(), document.getProgram(), buttonName, triggerName,
                readOnly ? null : activity::openBlocks);
    }

    boolean hasUnsavedChanges() {
        return activity.hasSceneChanges();
    }

    boolean save() {
        if (!mounted || readOnly || savePath == null) return false;
        if (!activity.saveScenes()) {
            message("Não foi possível salvar. As alterações continuam abertas.");
            return false;
        }
        message(activity.getString(R.string.game_3d_scenes_saved));
        sync();
        return true;
    }

    boolean beforeSwitchingScenes() {
        if (!mounted || readOnly || previewRequest || playing) return false;
        clearPlacement();
        return true;
    }

    void sceneChanged() {
        if (hudOverlay != null) hudOverlay.resetGesture();
        if (!mounted) return;
        documentId = UUID.randomUUID().toString();
        selected = 0;
        propertiesOpen = false;
        changed();
        refreshSceneLabel();
    }

    void refreshSceneLabel() {
        if (!mounted) return;
        sceneLabel.setText(activity.currentSceneTitle());
        renderEvents();
        if (quickProperties != null) renderProperties();
        sync();
    }

    void detach() {
        if (!mounted) return;
        clearPlacement();
        mounted = false;
        if (tabListener != null) tabs.removeOnTabSelectedListener(tabListener);
        stage.setOnDragListener(null);
        hudOverlay.setCallbacks(null);
        hudOverlay.setImageStore(null);
        railScroll.animate().cancel();
        bridge.setListener(null);
    }

    boolean handleBack() {
        if (!mounted) return false;
        if (previewRequest || playing) {
            setPreview(false);
            return true;
        }
        if (armedShape != null) {
            clearPlacement();
            return true;
        }
        if (fullscreen) {
            fullscreen = false;
            sync();
            return true;
        }
        if (tab == 0 && propertiesOpen) {
            propertiesOpen = false;
            sync();
            return true;
        }
        if (tab != 0) {
            tabs.selectTab(tabs.getTabAt(0));
            return true;
        }
        return false;
    }

    @Override public void viewportReady() {
        if (!mounted) return;
        ready = true;
        viewportMoveMode = null;
        publish();
        bridge.command("grid", Boolean.toString(grid));
        bridge.command("navigation_lock", Boolean.toString(cameraLocked));
        sync();
    }

    @Override public void objectSelected(int id) {
        if (!mounted || playing || tab != 0 || armedShape != null) return;
        select(id);
    }

    @Override public void placementRequested(String coordinatesJson) {
        if (!mounted || readOnly || playing || tab != 0 || armedShape == null) return;
        // Claim the arm token before changing the document; an extra callback cannot insert again.
        String shape = armedShape;
        var model = armedModel;
        clearPlacement();
        try {
            JsonElement parsed = JsonParser.parseString(coordinatesJson);
            if (!parsed.isJsonArray() || parsed.getAsJsonArray().size() != 3) return;
            JsonArray coords = parsed.getAsJsonArray();
            for (JsonElement value : coords) if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return;
            double x = coords.get(0).getAsDouble(), y = coords.get(1).getAsDouble(), z = coords.get(2).getAsDouble();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
            double originY = "camera".equals(shape) || "point_light".equals(shape) || "physics_box".equals(shape) ? y : Math.rint(y);
            int id = model == null ? document.insert(shape, Math.rint(x), originY, Math.rint(z))
                    : document.insertModel(model.id(), model.displayName(), Math.rint(x), Math.rint(y), Math.rint(z));
            if (id == 0) {
                message("Não foi possível inserir esse objeto nessa posição.");
                return;
            }
            selected = id;
            propertiesOpen = true;
            changed();
        } catch (RuntimeException invalid) {
            message("O ponto selecionado não é válido.");
        }
    }

    @Override public void moveRequested(String frameDocument, int revision, int id, String coordinatesJson) {
        if (!canMoveNow() || id != selected || !documentId.equals(frameDocument)
                || !bridge.matches(frameDocument, revision, id)) return;
        if (Game3DNativeMoveEdit.apply(document, id, coordinatesJson)) changed();
    }

    @Override public void scaleRequested(String frameDocument, int revision, int id, String coordinatesJson) {
        if (!resizeMode || !canScaleNow() || id != selected || !documentId.equals(frameDocument)
                || !bridge.matches(frameDocument, revision, id)) return;
        if (Game3DNativeMoveEdit.applyScale(document, id, coordinatesJson)) changed();
    }

    private boolean canMoveNow() { return (moveMode || cameraLocked) && canDragNow(); }

    private boolean canScaleNow() { return canDragNow() && supportsScale(document.getObject(selected)); }

    private static boolean supportsScale(JsonObject object) {
        return !Game3DNativeDocument.isCamera(object) && !Game3DNativeDocument.isPointLight(object)
                && !Game3DNativeDocument.isSpawnPoint(object);
    }

    private boolean canDragNow() {
        return ready && mounted && !readOnly && !playing && !previewRequest
                && tab == 0 && armedShape == null
                && !Game3DNativeDocument.isHudObject(document.getObject(selected));
    }

    private void syncMoveMode() {
        if (!ready) return;
        String next = "off";
        if (canDragNow()) {
            if (resizeMode && canScaleNow()) next = cameraLocked && moveSnap ? "resize_snap" : "resize";
            else if (moveMode) next = moveSnap ? "snap" : "free";
            else if (cameraLocked && moveSnap) next = "off_snap";
        }
        if (next.equals(viewportMoveMode)) return;
        viewportMoveMode = next;
        // Invalidate any queued release from before a mode/context change.
        publish();
        boolean resizing = next.startsWith("resize");
        bridge.command("move", resizing ? next.equals("resize_snap") ? "off_snap" : "off" : next);
        bridge.command("scale", resizing ? "free" : "off");
    }

    @Override public void previewChanged(boolean active) {
        if (!mounted) return;
        if (active && !previewRequest && !playing) {
            bridge.command("preview", "false");
            return;
        }
        if (previewRequest && !active && !playing) message("Não foi possível iniciar o teste.");
        previewRequest = false;
        playing = active;
        // The Godot editor viewport is detached during preview.
        viewportMoveMode = null;
        sync();
    }

    private boolean editableObject(int id) {
        JsonObject object = document.getObject(id);
        return !readOnly && object != null && !object.get("locked").getAsBoolean();
    }

    private static boolean isCharacter(JsonObject object) {
        return object != null && "character".equals(object.get("shape").getAsString());
    }

    private boolean allowSingletonPlacement(String shape) {
        if ("hud_joystick".equals(shape) && document.hasShape(shape)) {
            message(activity.getString(R.string.game_3d_hud_already_placed, SHAPES.get(shape)));
            return false;
        }
        if (Game3DNativeDocument.isPositionedHud(shape) && document.countShape(shape) >= Game3DNativeDocument.HUD_LAYOUT_LIMIT) {
            message("A cena já atingiu o limite para " + SHAPES.get(shape) + ".");
            return false;
        }
        if ("particles_3d".equals(shape) && document.countShape(shape) >= Game3DNativeDocument.PARTICLE_EMITTER_LIMIT) {
            message("A cena já tem oito emissores de partículas.");
            return false;
        }
        if ("physics_box".equals(shape) && document.countShape(shape) >= Game3DNativeDocument.PHYSICS_BOX_LIMIT) {
            message("A cena já tem oito corpos físicos de caixa.");
            return false;
        }
        if ("spawn_point".equals(shape) && document.hasShape(shape)) {
            message("A cena já tem um ponto de início.");
            return false;
        }
        if ("trigger_box".equals(shape) && document.hasShape(shape)) {
            message("A cena já tem um gatilho. Use a aba Objetos para editá-lo.");
            return false;
        }
        if ("collider_box".equals(shape) && document.countShape(shape) >= Game3DNativeDocument.BOX_COLLIDER_LIMIT) {
            message("A cena já tem 24 colisores de caixa.");
            return false;
        }
        if ("point_light".equals(shape) && document.countShape(shape) >= Game3DNativeDocument.POINT_LIGHT_LIMIT) {
            message("A cena já tem quatro luzes pontuais.");
            return false;
        }
        if (!"character".equals(shape) || !document.hasCharacter()) return true;
        message(activity.getString(R.string.game_3d_character_already_placed));
        return false;
    }

    private void arm(String shape) {
        if (!ready || readOnly || playing || previewRequest || waitingDrop || !allowSingletonPlacement(shape)) return;
        if ("hud_image".equals(shape)) {
            clearPlacement();
            activity.pickHudImage(-1, -1);
            return;
        }
        if (Game3DNativeDocument.isPositionedHud(shape)) {
            clearPlacement();
            armedShape = shape;
            sync();
            message("Toque na tela para colocar: " + SHAPES.get(shape) + ".");
            return;
        }
        if (Game3DNativeDocument.isHudShape(shape)) {
            insertHudWidget(shape);
            return;
        }
        beginPlacement(shape, null);
        message("character".equals(shape)
                ? activity.getString(R.string.game_3d_character_place)
                : "Toque no cenário para inserir " + SHAPES.get(shape) + ".");
    }

    boolean armImportedModel(Game3DModelAssets.Asset model) {
        if (!mounted || !ready || readOnly || playing || previewRequest || waitingDrop) return false;
        if (tab != 0) tabs.selectTab(tabs.getTabAt(0));
        beginPlacement("model", model);
        message(activity.getString(R.string.game_3d_model_place, model.displayName()));
        return true;
    }

    boolean armImportedHudImage(Game3DHudImageAssets.Asset image, int x, int y) {
        String shape = "hud_image";
        if (!mounted || !ready || readOnly || playing || previewRequest || waitingDrop
                || !allowSingletonPlacement(shape)) return false;
        if (tab != 0) tabs.selectTab(tabs.getTabAt(0));
        clearPlacement();
        armedShape = shape;
        armedHudImage = image;
        if (x >= 0 && y >= 0) return placeHudWidget(shape, x, y);
        sync();
        message("Toque na tela para colocar a Imagem HUD.");
        return true;
    }

    private boolean insertHudWidget(String shape) {
        if (document.hasShape(shape)) {
            message(activity.getString(R.string.game_3d_hud_already_placed, SHAPES.get(shape)));
            return false;
        }
        clearPlacement();
        int id = document.insert(shape, 0, 0, 0);
        if (id == 0) {
            message(activity.getString(R.string.game_3d_hud_place_error));
            return false;
        }
        selected = id;
        propertiesOpen = true;
        changed();
        message(activity.getString(R.string.game_3d_hud_placed, SHAPES.get(shape)));
        return true;
    }

    private void beginPlacement(String shape, Game3DModelAssets.Asset model) {
        clearPlacement();
        armedShape = shape;
        armedModel = model;
        waitingDrop = false;
        gestureEpoch++;
        bridge.command("arm", "true");
        sync();
    }

    private boolean handleStageDrag(View view, DragEvent event) {
        if (readOnly || !ready || playing || previewRequest || !(event.getLocalState() instanceof String shape)
                || !SHAPES.containsKey(shape)) return false;
        if (event.getAction() == DragEvent.ACTION_DRAG_STARTED) return !waitingDrop;
        if (event.getAction() != DragEvent.ACTION_DROP) return true;
        if (waitingDrop || view.getWidth() == 0 || view.getHeight() == 0 || !allowSingletonPlacement(shape)) return false;
        clearPlacement();
        double x = event.getX() / view.getWidth(), y = event.getY() / view.getHeight();
        if (!(x >= 0 && x < 1 && y >= 0 && y < 1)) return false;
        int hudX = (int) Math.round(x * 1000), hudY = (int) Math.round(y * 1000);
        if ("hud_image".equals(shape)) return activity.pickHudImage(hudX, hudY);
        if (Game3DNativeDocument.isPositionedHud(shape)) return placeHudWidget(shape, hudX, hudY);
        if (Game3DNativeDocument.isHudShape(shape)) return insertHudWidget(shape);
        armedShape = shape;
        waitingDrop = true;
        long epoch = ++gestureEpoch;
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        bridge.command("drop", json.toString());
        root.postDelayed(() -> {
            if (mounted && waitingDrop && gestureEpoch == epoch) {
                clearPlacement();
                message("Não foi possível colocar o objeto nesse ponto.");
            }
        }, 1800);
        sync();
        return true;
    }

    private boolean placeHudWidget(String shape, int x, int y) {
        if (!mounted || readOnly || playing || previewRequest || tab != 0 || !Game3DNativeDocument.isPositionedHud(shape)
                || !allowSingletonPlacement(shape)) return false;
        Game3DHudImageAssets.Asset image = "hud_image".equals(shape) ? armedHudImage : null;
        clearPlacement();
        int width = Game3DNativeDocument.defaultHudWidth(shape);
        int height = Game3DNativeDocument.defaultHudHeight(shape);
        boolean center = "hud_joystick".equals(shape) || "hud_image".equals(shape);
        int left = Math.max(0, Math.min(1000 - width, center ? x - width / 2 : x));
        int top = Math.max(0, Math.min(1000 - height, center ? y - height / 2 : y));
        int id = "hud_image".equals(shape)
                ? document.insertHudImage(image, left, top)
                : document.insertPositionedHud(shape, left, top);
        if (id == 0) return false;
        selected = id;
        propertiesOpen = true;
        changed();
        return true;
    }

    private void moveHudWidget(int id, int x, int y) {
        if (!mounted || tab != 0 || id != selected || !editableObject(id) || playing || previewRequest) return;
        var node = document.getObject(id);
        if (node == null) return;
        String shape = node.get("shape").getAsString();
        if (!Game3DNativeDocument.isPositionedHud(shape)) return;
        var next = Game3DNativeDocument.hudLayoutForEditor(node).deepCopy();
        next.addProperty("x", x);
        next.addProperty("y", y);
        if (writeHudWidget(id, shape, next)) changed();
    }

    private boolean writeHudWidget(int id, String shape, JsonObject layout) {
        var patch = new JsonObject();
        patch.add(shape, layout);
        return document.updateObject(id, patch);
    }

    private void clearPlacement() {
        if (armedShape == null) return;
        armedShape = null;
        armedModel = null;
        armedHudImage = null;
        waitingDrop = false;
        gestureEpoch++;
        bridge.command("arm", "false");
        sync();
    }

    private MaterialButton sketchwareTool(LinearLayout parent, int icon, String description, Runnable action) {
        MaterialButton button = (MaterialButton) activity.getLayoutInflater()
                .inflate(R.layout.game3d_native_canvas_tool, parent, false);
        button.setIconResource(icon);
        button.setCheckable(true);
        setToolDescription(button, description);
        button.setOnClickListener(view -> action.run());
        parent.addView(button);
        return button;
    }

    private static void setToolDescription(MaterialButton button, String description) {
        button.setContentDescription(description);
        if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(description);
    }

    private void showCanvasToolsPopup(View anchor) {
        if (!ready || playing || previewRequest) return;
        PopupMenu menu = new PopupMenu(activity, anchor);
        var entries = menu.getMenu();
        boolean hudSelected = Game3DNativeDocument.isHudObject(document.getObject(selected));
        entries.add(0, 1, 0, "Mostrar grade").setIcon(R.drawable.ic_mtrl_grid).setCheckable(true).setChecked(grid);
        entries.add(0, 2, 0, "Vista do cenário").setIcon(R.drawable.ic_mtrl_camera).setEnabled(!cameraLocked);
        entries.add(0, 3, 0, "Centralizar no objeto").setIcon(R.drawable.ic_mtrl_center)
                .setEnabled(!cameraLocked && selected != 0 && !hudSelected);
        entries.add(0, 10, 1, "Travar câmera de edição").setIcon(R.drawable.ic_game_lock)
                .setCheckable(true).setChecked(cameraLocked).setEnabled(tab == 0 && !readOnly);
        entries.add(4, 5, 4, R.string.game_engine_toggle_inspector).setIcon(R.drawable.ic_mtrl_tune)
                .setCheckable(true).setChecked(propertiesOpen && !fullscreen);
        entries.add(4, 6, 5, R.string.game_engine_toggle_palette).setIcon(R.drawable.ic_mtrl_palette)
                .setCheckable(true).setChecked(paletteScroll.getVisibility() == View.VISIBLE);
        entries.add(0, 4, 6, fullscreen ? "Restaurar painéis" : "Ampliar cena").setIcon(R.drawable.ic_mtrl_blueprint);
        entries.add(0, 7, 7, "Mover nos eixos").setCheckable(true).setChecked(moveMode)
                .setEnabled(!readOnly && tab == 0 && !hudSelected);
        entries.add(0, 8, 8, "Snap de movimento (0,25)").setCheckable(true).setChecked(moveSnap)
                .setEnabled(!readOnly && tab == 0 && !hudSelected);
        entries.add(0, 9, 9, "Redimensionar na cena").setCheckable(true).setChecked(resizeMode)
                .setEnabled(!readOnly && tab == 0 && !hudSelected && supportsScale(document.getObject(selected)));
        if (Build.VERSION.SDK_INT >= 29) menu.setForceShowIcon(true);
        if (anchor instanceof MaterialButton button) button.setChecked(true);
        menu.setOnDismissListener(popup -> {
            if (anchor instanceof MaterialButton button) button.setChecked(false);
        });
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> {
                    grid = !grid;
                    bridge.command("grid", Boolean.toString(grid));
                }
                case 2 -> chooseView();
                case 3 -> bridge.command("focus", "");
                case 4 -> fullscreen = !fullscreen;
                case 5 -> {
                    propertiesOpen = fullscreen || !propertiesOpen;
                    fullscreen = false;
                }
                case 6 -> {
                    paletteOpen = fullscreen || !paletteOpen;
                    fullscreen = false;
                }
                case 7 -> {
                    if (readOnly || tab != 0) return false;
                    moveMode = !moveMode;
                    if (moveMode) {
                        resizeMode = false;
                        clearPlacement();
                        message("Selecione um objeto e arraste uma das setas.");
                    }
                }
                case 8 -> {
                    if (readOnly || tab != 0) return false;
                    moveSnap = !moveSnap;
                }
                case 9 -> {
                    if (readOnly || tab != 0) return false;
                    if (resizeMode) resizeMode = false;
                    else startResizeTool();
                }
                case 10 -> {
                    if (tab != 0 || readOnly) return false;
                    cameraLocked = !cameraLocked;
                    // Revisions isolate pending transform callbacks from the old lock mode.
                    publish();
                    bridge.command("navigation_lock", Boolean.toString(cameraLocked));
                    message(cameraLocked ? "Câmera travada. Selecione e arraste um objeto." : "Câmera de edição destravada.");
                }
                default -> { return false; }
            }
            sync();
            return true;
        });
        menu.show();
    }

    private void startResizeTool() {
        moveMode = false;
        resizeMode = true;
        clearPlacement();
        message(selected == 0 ? "Selecione um objeto e arraste os quadrados dos eixos."
                : "Arraste um quadrado colorido para ajustar aquele eixo.");
        sync();
    }

    private void chooseView() {
        if (!ready || playing || cameraLocked) return;
        String[] titles = {"Perspectiva", "Ortográfica", "Frente", "Trás", "Topo", "Base", "Esquerda", "Direita"};
        String[] keys = {"perspective", "orthographic", "front", "back", "top", "bottom", "left", "right"};
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Vista do cenário")
                .setItems(titles, (dialog, which) -> bridge.command("view", keys[which]))
                .show();
    }

    private void setPreview(boolean active) {
        if (!ready) return;
        if (active) clearPlacement();
        previewRequest = active;
        if (!active) playing = false;
        // Rotate the revision even with Move disabled and before Godot transitions.
        publish();
        syncMoveMode();
        bridge.command("preview", Boolean.toString(active));
        sync();
    }

    private void select(int id) {
        if (id != 0 && document.getObject(id) == null) return;
        propertiesOpen = id != 0;
        if (id != selected) {
            selected = id;
            renderProperties();
            publish();
        }
        sync();
    }

    private void changed() {
        editRevision++;
        if (selected != 0 && document.getObject(selected) == null) {
            selected = 0;
            propertiesOpen = false;
        }
        renderProperties();
        if (tab == 2) renderObjects();
        publish();
        sync();
        activity.scheduleAutosave();
    }

    private void publish() { bridge.publish(document.snapshot().toString(), selected, documentId); }

    private void history(boolean backwards) {
        if (readOnly || playing) return;
        clearPlacement();
        if (backwards ? document.undo() : document.redo()) changed();
    }

    private void renderObjects() {
        objects.removeAllViews();
        section(objects, "Objetos da cena");
        var nodes = document.objects();
        if (nodes.isEmpty()) text(objects, "A cena ainda não tem objetos.");
        for (JsonObject node : nodes) {
            int id = node.get("id").getAsInt();
            String label = node.get("name").getAsString() + " · #" + id;
            command(objects, label, () -> {
                select(id);
                tabs.selectTab(tabs.getTabAt(0));
            });
        }
    }

    private void renderProperties() {
        if (quickProperties != null) quickProperties.render(document.getObject(selected));
    }

    private void showPropertyDialog(int id, Game3DNativeQuickProperties.Field field) {
        JsonObject node = document.getObject(id);
        if (node == null || playing || previewRequest) return;
        boolean editable = editableObject(id);
        boolean camera = Game3DNativeDocument.isCamera(node);
        boolean light = Game3DNativeDocument.isPointLight(node);
        boolean spawn = Game3DNativeDocument.isSpawnPoint(node);
        if (field == Game3DNativeQuickProperties.Field.TERRAIN) {
            if (Game3DNativeDocument.isTerrain(node)) showTerrain(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.SURFACE_TEXTURE) {
            if (Game3DNativeDocument.supportsSurfaceTexture(node.get("shape").getAsString())) {
                showSurfaceTexture(id, node, editable);
            }
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.PARTICLES) {
            if (Game3DNativeDocument.isEmitter(node)) showParticles(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.HUD_IMAGE) {
            if ("hud_image".equals(node.get("shape").getAsString())) showHudImageLayout(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.HUD_TEXT || field == Game3DNativeQuickProperties.Field.HUD_BAR) {
            String shape = node.get("shape").getAsString();
            if (Game3DNativeDocument.isPositionedHud(shape)) showHudWidget(id, shape, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.WORLD_TEXT) {
            if (Game3DNativeDocument.isWorldText(node)) showWorldText(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.PHYSICS_BOX) {
            if (Game3DNativeDocument.isPhysicsBox(node)) showPhysicsBox(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.SPAWN_LINK) {
            if (isCharacter(node)) showSpawnLink(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.CHARACTER_APPEARANCE) {
            if (isCharacter(node)) showCharacterAppearance(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.POINT_LIGHT) {
            if (light) showPointLight(id, node, editable);
            return;
        }
        if (field == Game3DNativeQuickProperties.Field.CAMERA_PREVIEW) {
            if (camera && editable && document.setCameraPreview(id, document.cameraPreviewId() != id)) changed();
            else message("Não foi possível alterar o uso da câmera na prévia.");
            return;
        }
        if ((camera || light || spawn) && (field == Game3DNativeQuickProperties.Field.POSITION_AND_SIZE
                || field == Game3DNativeQuickProperties.Field.TRANSFORM
                || field == Game3DNativeQuickProperties.Field.SCALE)) return;
        if ((light || spawn) && field == Game3DNativeQuickProperties.Field.ROTATION) return;
        if (Game3DNativeDocument.isHudObject(node)
                && field != Game3DNativeQuickProperties.Field.NAME && field != Game3DNativeQuickProperties.Field.STATE) return;
        if (field == Game3DNativeQuickProperties.Field.BOX_COLLIDER) {
            if ("model".equals(node.get("shape").getAsString())) showBoxCollider(id, node, editable);
            return;
        }
        String title = switch (field) {
            case NAME -> "Nome";
            case POSITION -> "Posição";
            case POSITION_AND_SIZE -> "Posição e tamanho";
            case TRANSFORM -> "Transformação";
            case ROTATION -> "Rotação";
            case SCALE -> "Escala";
            case STATE -> "Estado do objeto";
            case COMPONENT, BOX_COLLIDER, CAMERA_PREVIEW, POINT_LIGHT, SPAWN_LINK, CHARACTER_APPEARANCE, PHYSICS_BOX, WORLD_TEXT, TERRAIN, SURFACE_TEXTURE, PARTICLES, HUD_TEXT, HUD_BAR, HUD_IMAGE -> null;
        };
        if (title == null) return;
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(title).setView(scroll).setNegativeButton(editable || field == Game3DNativeQuickProperties.Field.STATE && !readOnly ? "Cancelar" : "Fechar", null);
        int groupMask = switch (field) {
            case POSITION -> 1;
            case POSITION_AND_SIZE -> 5;
            case TRANSFORM -> 7;
            case ROTATION -> 2;
            case SCALE -> 4;
            default -> 0;
        };
        EditText nameInput = field == Game3DNativeQuickProperties.Field.NAME
                ? input(body, "Nome", node.get("name").getAsString(), false, editable) : null;
        EditText[][] axes = new EditText[3][3];
        for (int group = 0; group < FIELDS.length; group++) {
            if ((groupMask & (1 << group)) == 0) continue;
            section(body, FIELD_LABELS[group]);
            JsonArray values = node.getAsJsonArray(FIELDS[group]);
            LinearLayout row = new LinearLayout(activity);
            body.addView(row);
            for (int axis = 0; axis < AXES.length; axis++) {
                LinearLayout column = new LinearLayout(activity);
                column.setOrientation(LinearLayout.VERTICAL);
                row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
                text(column, AXES[axis]);
                axes[group][axis] = input(column, FIELD_LABELS[group] + " " + AXES[axis],
                        number(values.get(axis).getAsDouble()), true, editable);
            }
        }
        CheckBox link = (groupMask & 4) != 0 && editable ? check(body, "Vincular escala", false, true) : null;
        boolean state = field == Game3DNativeQuickProperties.Field.STATE;
        CheckBox visible = state ? check(body, "Visível", node.get("visible").getAsBoolean(), editable) : null;
        CheckBox active = state && !camera ? check(body, "Ativo", node.get("active").getAsBoolean(), editable) : null;
        if (state && Game3DNativeDocument.isBoxCollider(node)) {
            text(body, "O volume bloqueia a passagem quando está visível e ativo. Na prévia, não é desenhado.");
        }
        if (state && spawn) text(body, "Se estiver oculto ou desativado, a prévia usa a posição original do personagem.");
        CheckBox locked = state ? check(body, "Bloquear", node.get("locked").getAsBoolean(), !readOnly) : null;
        if (editable && field == Game3DNativeQuickProperties.Field.TRANSFORM) {
            builder.setNeutralButton("Redefinir", null);
        } else if (editable && field == Game3DNativeQuickProperties.Field.SCALE && selected == id && tab == 0) {
            builder.setNeutralButton("Arrastar na cena", null);
        }
        if (editable || state && !readOnly) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            var reset = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
            if (reset != null) reset.setOnClickListener(view -> {
                if (field == Game3DNativeQuickProperties.Field.SCALE) {
                    dialog.dismiss();
                    startResizeTool();
                    return;
                }
                for (int group = 0; group < FIELDS.length; group++) {
                    for (EditText axis : axes[group]) axis.setText(group == 2 ? "1" : "0");
                }
                if (link != null) link.setChecked(false);
            });
            var apply = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
            if (apply == null) return;
            apply.setOnClickListener(v -> {
                JsonObject patch = new JsonObject();
                if (nameInput != null) {
                    String label = nameInput.getText().toString().trim();
                    if (label.isEmpty()) { nameInput.setError("Informe um nome."); return; }
                    patch.addProperty("name", label);
                }
                for (int group = 0; group < FIELDS.length; group++) {
                    if ((groupMask & (1 << group)) == 0) continue;
                    JsonArray original = node.getAsJsonArray(FIELDS[group]);
                    double[] values = new double[3];
                    int edited = -1;
                    for (int axis = 0; axis < AXES.length; axis++) {
                        EditText input = axes[group][axis];
                        try {
                            values[axis] = Double.parseDouble(input.getText().toString().trim().replace(',', '.'));
                            if (!Double.isFinite(values[axis])) throw new NumberFormatException();
                        } catch (NumberFormatException invalid) {
                            input.setError("Informe um número válido.");
                            input.requestFocus();
                            return;
                        }
                        if (edited < 0 && values[axis] != original.get(axis).getAsDouble()) edited = axis;
                    }
                    if (group == 2 && edited >= 0 && link != null && link.isChecked()) {
                        double factor = values[edited] / original.get(edited).getAsDouble();
                        for (int axis = 0; axis < AXES.length; axis++) {
                            values[axis] = original.get(axis).getAsDouble() * factor;
                            if (!Double.isFinite(values[axis])) {
                                axes[group][edited].setError("Escala inválida.");
                                return;
                            }
                        }
                    }
                    JsonArray next = new JsonArray();
                    for (double value : values) next.add(value);
                    patch.add(FIELDS[group], next);
                }
                if (state) {
                    if (editable) {
                        patch.addProperty("visible", visible.isChecked());
                        if (active != null) patch.addProperty("active", active.isChecked());
                    }
                    patch.addProperty("locked", locked.isChecked());
                }
                patch.entrySet().removeIf(entry -> entry.getValue().equals(node.get(entry.getKey())));
                if (!patch.entrySet().isEmpty()) {
                    if (!document.updateObject(id, patch)) {
                        message("Não foi possível aplicar. Confira os valores e o estado do objeto.");
                        return;
                    }
                    changed();
                }
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showCharacterAppearance(int id, JsonObject actor, boolean editable) {
        var visual = actor.getAsJsonObject("character_visual");
        var dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Aparência do personagem")
                .setMessage(visual == null
                        ? "Cápsula padrão. Você pode importar um GLB compatível (até 2 MiB)."
                        : "Modelo GLB importado. Use os blocos de Animação nos Eventos para tocar um clipe.")
                .setNegativeButton("Fechar", null);
        if (editable) {
            dialog.setPositiveButton("Importar GLB", (ignored, which) -> activity.pickCharacterModel(id));
            if (visual != null) {
                dialog.setNeutralButton("Voltar para cápsula", (ignored, which) -> restoreCharacterCapsule(id));
            }
        }
        dialog.show();
    }

    String characterEditVisit() { return documentId; }

    boolean canEditCharacterAppearance(int id) {
        return mounted && !playing && !previewRequest && tab == 0
                && editableObject(id) && isCharacter(document.getObject(id));
    }

    void applyCharacterAppearance(int id, Game3DCharacterAssets.Asset asset) {
        if (!canEditCharacterAppearance(id)) return;
        var current = document.getObject(id).getAsJsonObject("character_visual");
        if (current != null && asset.id().equals(current.get("asset_id").getAsString()) && !current.has("clip")) return;
        if (document.setCharacterVisual(id, asset)) changed();
        else message("Não foi possível alterar a aparência do personagem.");
    }

    private void restoreCharacterCapsule(int id) {
        if (!canEditCharacterAppearance(id)) return;
        if (document.clearCharacterVisual(id)) changed();
        else message("Não foi possível restaurar a cápsula.");
    }

    private void showSpawnLink(int actorId, JsonObject actor, boolean editable) {
        if (!editable) {
            message("Desbloqueie o personagem para alterar o ponto de início.");
            return;
        }
        int current = actor.has("spawn_point_id") ? actor.get("spawn_point_id").getAsInt() : 0;
        var ids = new ArrayList<Integer>();
        var names = new ArrayList<String>();
        ids.add(0);
        names.add("Nenhum");
        for (JsonObject object : document.objects()) {
            if (Game3DNativeDocument.isSpawnPoint(object)) {
                ids.add(object.get("id").getAsInt());
                names.add(object.get("name").getAsString());
            }
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Ponto de início")
                .setSingleChoiceItems(names.toArray(new String[0]), ids.indexOf(current), (dialog, option) -> {
                    int target = ids.get(option);
                    if (target == current) { dialog.dismiss(); return; }
                    if (!editableObject(actorId) || !document.setSpawnPoint(actorId, target)) {
                        message("Não foi possível alterar o ponto de início.");
                        return;
                    }
                    dialog.dismiss();
                    changed();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showPhysicsBox(int id, JsonObject node, boolean editable) {
        JsonObject settings = node.getAsJsonObject("rigid_body");
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        section(body, "Massa (kg)");
        EditText mass = input(body, "De 0,1 a 100 kg", number(settings.get("mass").getAsDouble()), true, editable);
        CheckBox gravity = check(body, "Usar gravidade", settings.get("gravity").getAsBoolean(), editable);
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Física").setView(scroll).setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                double value = boundedDecimal(mass, .1, 100, "Use um valor de 0,1 a 100 kg.");
                if (!Double.isFinite(value)) return;
                if (!document.setPhysicsBox(id, value, gravity.isChecked())) {
                    message("Não foi possível alterar o corpo físico.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showSurfaceTexture(int id, JsonObject node, boolean editable) {
        boolean hasTexture = node.has("surface_texture");
        var dialog = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.game_3d_surface_texture)
                .setMessage(hasTexture ? R.string.game_3d_surface_texture_set
                        : R.string.game_3d_surface_texture_hint)
                .setNegativeButton(R.string.game_3d_surface_texture_close, null);
        if (editable) {
            dialog.setPositiveButton(hasTexture ? R.string.game_3d_surface_texture_replace
                    : R.string.game_3d_surface_texture_choose, (ignored, which) -> activity.pickSurfaceTexture(id));
            if (hasTexture) {
                dialog.setNeutralButton(R.string.game_3d_surface_texture_remove, (ignored, which) -> {
                    if (canEditSurfaceTexture(id) && document.clearSurfaceTexture(id)) changed();
                });
            }
        }
        dialog.show();
    }

    String surfaceTextureEditVisit() { return documentId; }
    long surfaceTextureEditRevision() { return editRevision; }

    boolean canEditSurfaceTexture(int id) {
        JsonObject object = document.getObject(id);
        return mounted && !playing && !previewRequest && tab == 0 && editableObject(id)
                && object != null && Game3DNativeDocument.supportsSurfaceTexture(object.get("shape").getAsString());
    }

    boolean applySurfaceTexture(int id, Game3DHudImageAssets.Asset asset) {
        if (!canEditSurfaceTexture(id)) return false;
        JsonObject current = document.getObject(id).getAsJsonObject("surface_texture");
        if (current != null && asset.id().equals(current.get("asset_id").getAsString())
                && asset.format().extension.equals(current.get("format").getAsString())) return true;
        if (!document.setSurfaceTexture(id, asset.id(), asset.format().extension)) return false;
        changed();
        return true;
    }

    private void showTerrain(int id, JsonObject node, boolean editable) {
        var profile = node.getAsJsonObject("terrain");
        var body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        String[] surfaces = {"grass", "earth", "stone"};
        var options = new android.widget.RadioGroup(activity);
        options.setOrientation(LinearLayout.HORIZONTAL);
        section(body, activity.getString(R.string.game_3d_terrain_surface));
        body.addView(options);
        int[] choiceIds = new int[surfaces.length];
        for (int i = 0; i < surfaces.length; i++) {
            var choice = new com.google.android.material.radiobutton.MaterialRadioButton(activity);
            choiceIds[i] = View.generateViewId();
            choice.setId(choiceIds[i]);
            choice.setText(Game3DNativeQuickProperties.surfaceLabel(surfaces[i]));
            choice.setMinHeight(dp(48));
            choice.setEnabled(editable);
            options.addView(choice, new android.widget.RadioGroup.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (surfaces[i].equals(profile.get("surface").getAsString())) options.check(choice.getId());
        }

        section(body, activity.getString(R.string.game_3d_terrain_heights));
        text(body, activity.getString(R.string.game_3d_terrain_grid_help));
        EditText[] fields = new EditText[Game3DNativeDocument.TERRAIN_POINT_COUNT];
        int width = Game3DNativeDocument.TERRAIN_GRID_SIZE;
        for (int z = 0; z < width; z++) {
            var row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            for (int x = 0; x < width; x++) {
                int index = z * width + x;
                var column = new LinearLayout(activity);
                column.setOrientation(LinearLayout.VERTICAL);
                row.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                var label = text(column, activity.getString(R.string.game_3d_terrain_grid_point, x - 1, z - 1));
                fields[index] = input(column, activity.getString(R.string.game_3d_terrain_height_point, x - 1, z - 1),
                        number(profile.getAsJsonArray("heights").get(index).getAsDouble()), true, editable);
                fields[index].setId(View.generateViewId());
                fields[index].setSelectAllOnFocus(true);
                label.setLabelFor(fields[index].getId());
            }
        }

        if (editable) {
            var presets = new LinearLayout(activity);
            presets.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(presets);
            command(presets, activity.getString(R.string.game_3d_terrain_hill),
                    () -> fillTerrainHeights(fields, new double[]{0, 0, 0, 0, 2, 0, 0, 0, 0}));
            command(presets, activity.getString(R.string.game_3d_terrain_valley),
                    () -> fillTerrainHeights(fields, new double[]{1, 0, 1, 1, -2, 1, 1, 0, 1}));
        }
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.game_3d_terrain_relief).setView(scroll)
                .setNegativeButton(editable ? R.string.game_3d_terrain_cancel : R.string.game_3d_terrain_close, null);
        if (editable) builder.setPositiveButton(R.string.game_3d_terrain_apply, null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                double[] heights = new double[fields.length];
                for (int i = 0; i < fields.length; i++) {
                    heights[i] = boundedDecimal(fields[i], Game3DNativeDocument.TERRAIN_MIN_HEIGHT,
                            Game3DNativeDocument.TERRAIN_MAX_HEIGHT, activity.getString(R.string.game_3d_terrain_range_error));
                    if (!Double.isFinite(heights[i])) return;
                }
                String surface = null;
                for (int i = 0; i < choiceIds.length; i++) {
                    if (choiceIds[i] == options.getCheckedRadioButtonId()) surface = surfaces[i];
                }
                if (!document.setTerrain(id, surface, heights)) {
                    message(activity.getString(R.string.game_3d_terrain_change_failed));
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static void fillTerrainHeights(EditText[] fields, double[] heights) {
        for (int i = 0; i < fields.length; i++) {
            fields[i].setError(null);
            fields[i].setText(number(heights[i]));
        }
    }

    private void showParticles(int id, JsonObject node, boolean editable) {
        JsonObject settings = node.getAsJsonObject("emitter");
        var body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        String[] keys = {"amount", "lifetime", "speed", "size", "gravity_y", "spread"};
        String[] labels = {"Quantidade (1 a 96)", "Duração da partícula (s)",
                "Velocidade inicial (m/s)", "Tamanho (m)", "Gravidade Y (m/s²)", "Abertura (°)"};
        double[] min = {1, 0.1, 0, 0.02, -30, 0};
        double[] max = {96, 6, 20, 1, 30, 180};
        EditText[] values = new EditText[keys.length];
        for (int n = 0; n < keys.length; n++) {
            section(body, labels[n]);
            values[n] = input(body, labels[n], number(settings.get(keys[n]).getAsDouble()), true, editable);
        }
        section(body, "Cor (#RRGGBB)");
        EditText color = input(body, "Cor (#RRGGBB)", settings.get("color").getAsString(), false, editable);
        if (editable) addColorPresets(body, color, "Cor das partículas");
        var loop = new com.google.android.material.checkbox.MaterialCheckBox(activity);
        loop.setText("Emissão contínua");
        loop.setChecked(settings.get("loop").getAsBoolean());
        loop.setEnabled(editable);
        body.addView(loop);
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Partículas 3D").setView(scroll).setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                var emitter = new JsonObject();
                for (int n = 0; n < keys.length; n++) {
                    double value = boundedDecimal(values[n], min[n], max[n],
                            "Use de " + number(min[n]) + " a " + number(max[n]) + ".");
                    if (!Double.isFinite(value)) return;
                    if (n == 0 && value != Math.rint(value)) {
                        values[n].setError("Use uma quantidade inteira.");
                        values[n].requestFocus();
                        return;
                    }
                    emitter.addProperty(keys[n], value);
                }
                String hex = color.getText().toString().trim();
                if (!hex.matches("#[0-9A-Fa-f]{6}")) {
                    color.setError("Use #RRGGBB, por exemplo #FFAA40.");
                    color.requestFocus();
                    return;
                }
                emitter.addProperty("color", hex.toUpperCase(java.util.Locale.ROOT));
                emitter.addProperty("loop", loop.isChecked());
                var patch = new JsonObject();
                patch.add("emitter", emitter);
                if (!document.updateObject(id, patch)) {
                    message("Não foi possível alterar as partículas.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showHudWidget(int id, String shape, JsonObject node, boolean editable) {
        var style = node.getAsJsonObject(shape);
        boolean bar = "hud_bar".equals(shape);
        var body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        String captionLabel = bar ? "Valor da barra (%)" : "Texto";
        section(body, bar ? captionLabel : "Texto na tela");
        EditText caption = input(body, captionLabel, style.get(bar ? "value" : "text").getAsString(), bar, editable);
        if (!bar) caption.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        section(body, "Cor (#RRGGBB)");
        EditText color = input(body, "Cor", style.get("color").getAsString(), false, editable);
        section(body, "Posição e tamanho em % da tela");
        String[] keys = {"x", "y", "width", "height"};
        String[] labels = {"X", "Y", "Largura", "Altura"};
        EditText[] dimensions = new EditText[keys.length];
        for (int i = 0; i < keys.length; i++) {
            section(body, labels[i]);
            dimensions[i] = input(body, labels[i], number(style.get(keys[i]).getAsDouble() / 10), true, editable);
        }
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(bar ? "Barra HUD" : "Texto HUD").setView(scroll).setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                var layout = new JsonObject();
                String captionValue = caption.getText().toString();
                if (bar) {
                    double value = boundedDecimal(caption, 0, 100, "Use de 0 a 100%.");
                    if (!Double.isFinite(value)) return;
                    if (value != Math.rint(value)) {
                        caption.setError("Use um número inteiro.");
                        return;
                    }
                    layout.addProperty("value", (int) value);
                } else {
                    if (captionValue.trim().isEmpty() || captionValue.codePointCount(0, captionValue.length()) > 80) {
                        caption.setError("Use de 1 a 80 caracteres em uma linha.");
                        return;
                    }
                    layout.addProperty("text", captionValue);
                }
                String hex = color.getText().toString().trim();
                if (!hex.matches("#[0-9A-Fa-f]{6}")) {
                    color.setError("Use #RRGGBB, por exemplo #FFFFFF.");
                    return;
                }
                layout.addProperty("color", hex.toUpperCase(java.util.Locale.ROOT));
                for (int i = 0; i < keys.length; i++) {
                    double v = boundedDecimal(dimensions[i], i < 2 ? 0 : 5, i < 2 ? 95 : 100,
                            i < 2 ? "Use de 0 a 95%." : "Use de 5 a 100%.");
                    if (!Double.isFinite(v)) return;
                    layout.addProperty(keys[i], Math.round(v * 10));
                }
                if (!writeHudWidget(id, shape, layout)) {
                    message("O item HUD precisa caber na tela. Revise a posição e o tamanho.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showHudImageLayout(int id, JsonObject node, boolean editable) {
        String shape = "hud_image";
        var style = node.getAsJsonObject(shape);
        var body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        section(body, "Posição e tamanho em % da tela");
        String[] keys = {"x", "y", "width", "height"};
        String[] labels = {"X", "Y", "Largura", "Altura"};
        EditText[] controls = new EditText[keys.length];
        for (int i = 0; i < keys.length; i++) {
            section(body, labels[i]);
            controls[i] = input(body, labels[i], number(style.get(keys[i]).getAsDouble() / 10), true, editable);
        }
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Imagem HUD").setView(scroll).setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                var layout = style.deepCopy();
                for (int i = 0; i < keys.length; i++) {
                    double v = boundedDecimal(controls[i], i < 2 ? 0 : 5, i < 2 ? 95 : 100,
                            i < 2 ? "Use de 0 a 95%." : "Use de 5 a 100%.");
                    if (!Double.isFinite(v)) return;
                    layout.addProperty(keys[i], Math.round(v * 10));
                }
                if (!writeHudWidget(id, shape, layout)) {
                    message("A imagem precisa caber na tela. Revise a posição e o tamanho.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void showWorldText(int id, JsonObject node, boolean editable) {
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        section(body, "Texto visível na cena");
        EditText caption = input(body, "Texto", node.get("world_text").getAsString(), false, editable);
        caption.setSingleLine(true);
        caption.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Texto 3D").setView(body).setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                var patch = new JsonObject();
                patch.addProperty("world_text", caption.getText().toString());
                if (!document.updateObject(id, patch)) {
                    caption.setError("Use de 1 a 80 caracteres em uma linha.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private void addColorPresets(LinearLayout body, EditText color, String title) {
        MaterialButton presets = new MaterialButton(activity);
        presets.setText("Cores prontas");
        body.addView(presets);
        presets.setOnClickListener(view -> {
            String[] names = {"Branco", "Vermelho", "Verde", "Azul", "Amarelo"};
            String[] colors = {"#FFFFFF", "#FF3030", "#30FF60", "#3070FF", "#FFD730"};
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                    .setTitle(title).setItems(names, (dialog, option) -> color.setText(colors[option]))
                    .setNegativeButton("Cancelar", null)
                    .show();
        });
    }

    private void showPointLight(int id, JsonObject node, boolean editable) {
        JsonObject settings = node.getAsJsonObject("point_light");
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        section(body, "Cor (#RRGGBB)");
        EditText color = input(body, "Cor (#RRGGBB)", settings.get("color").getAsString(), false, editable);
        if (editable) addColorPresets(body, color, "Cor da luz");
        section(body, "Intensidade (0 a 4)");
        EditText energy = input(body, "Intensidade", number(settings.get("energy").getAsDouble()), true, editable);
        section(body, "Alcance (0,25 a 30 m)");
        EditText range = input(body, "Alcance", number(settings.get("range").getAsDouble()), true, editable);
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Iluminação").setView(scroll)
                .setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            if (!editable) return;
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                String hex = color.getText().toString().trim();
                if (!hex.matches("#[0-9A-Fa-f]{6}")) {
                    color.setError("Use #RRGGBB, por exemplo #FF0000.");
                    color.requestFocus();
                    return;
                }
                double e = boundedDecimal(energy, 0, 4, "Use um valor de 0 a 4.");
                if (!Double.isFinite(e)) return;
                double r = boundedDecimal(range, .25, 30, "Use um valor de 0,25 a 30.");
                if (!Double.isFinite(r)) return;
                if (!document.setPointLight(id, hex, e, r)) {
                    message("Não foi possível alterar a luz pontual.");
                    return;
                }
                changed();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static double boundedDecimal(EditText field, double min, double max, String error) {
        String raw = field.getText().toString().trim().replace(',', '.');
        if (raw.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")) {
            double value = Double.parseDouble(raw);
            if (Double.isFinite(value) && value >= min && value <= max) return value;
        }
        field.setError(error);
        field.requestFocus();
        return Double.NaN;
    }

    private void showBoxCollider(int id, JsonObject node, boolean editable) {
        JsonObject box = node.getAsJsonObject("box_collider");
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), 0, dp(24), dp(8));
        text(body, "Caixa física fixa. Centro e tamanho são relativos à origem do modelo.");
        double[][] defaults = {{0, 0.5, 0}, {1, 1, 1}};
        String[] keys = {"center", "size"};
        String[] labels = {"Centro local", "Tamanho local"};
        EditText[][] fields = new EditText[2][3];
        for (int group = 0; group < labels.length; group++) {
            section(body, labels[group]);
            LinearLayout row = new LinearLayout(activity);
            body.addView(row);
            for (int axis = 0; axis < AXES.length; axis++) {
                LinearLayout column = new LinearLayout(activity);
                column.setOrientation(LinearLayout.VERTICAL);
                row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
                text(column, AXES[axis]);
                double value = box == null ? defaults[group][axis] : box.getAsJsonArray(keys[group]).get(axis).getAsDouble();
                fields[group][axis] = input(column, labels[group] + " " + AXES[axis], number(value), true, editable);
            }
        }
        var scroll = new android.widget.ScrollView(activity);
        scroll.addView(body);
        var builder = new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Colisão de caixa").setView(scroll)
                .setNegativeButton(editable ? "Cancelar" : "Fechar", null);
        if (editable) {
            builder.setPositiveButton(box == null ? "Ativar" : "Aplicar", null);
            if (box != null) builder.setNeutralButton("Desativar", null);
        }
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            var remove = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
            if (remove != null) remove.setOnClickListener(view -> {
                if (!applyBoxCollider(id, null, null)) return;
                dialog.dismiss();
            });
            var apply = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
            if (apply != null) apply.setOnClickListener(view -> {
                double[][] result = new double[2][3];
                for (int group = 0; group < result.length; group++) {
                    for (int axis = 0; axis < result[group].length; axis++) {
                        var field = fields[group][axis];
                        try {
                            double value = Double.parseDouble(field.getText().toString().trim().replace(',', '.'));
                            if (!Double.isFinite(value) || value < (group == 0 ? -100 : 0.01) || value > 100) {
                                throw new NumberFormatException();
                            }
                            result[group][axis] = value;
                        } catch (NumberFormatException invalid) {
                            field.setError(group == 0 ? "Use um valor de -100 a 100." : "Use um valor de 0,01 a 100.");
                            field.requestFocus();
                            return;
                        }
                    }
                }
                if (applyBoxCollider(id, result[0], result[1])) dialog.dismiss();
            });
        });
        dialog.show();
    }

    private boolean applyBoxCollider(int id, double[] center, double[] size) {
        if (!editableObject(id) || !document.setModelBoxCollider(id, center, size)) {
            message("Não foi possível alterar a colisão deste modelo.");
            return false;
        }
        changed();
        return true;
    }

    private CheckBox check(LinearLayout parent, String label, boolean checked, boolean enabled) {
        CheckBox control = new CheckBox(activity);
        control.setText(label);
        control.setMinHeight(dp(44));
        control.setChecked(checked);
        control.setEnabled(enabled);
        parent.addView(control);
        return control;
    }

    private void confirmDelete() {
        int id = selected;
        JsonObject node = document.getObject(id);
        if (node == null) return;
        if (document.isAssignedSpawnPoint(id)) {
            message("Desvincule o ponto de início no cartão do Personagem antes de excluí-lo.");
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Excluir objeto")
                .setMessage("Excluir " + node.get("name").getAsString()
                        + (Game3DNativeDocument.isHudObject(node) ? "?" : " e seus objetos filhos?"))
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Excluir", (dialog, which) -> {
                    if (document.delete(id)) changed();
                    else message("Não foi possível excluir o objeto.");
                }).show();
    }

    private void sync() {
        if (!mounted || initializing) return;
        syncMoveMode();
        boolean preview = playing || previewRequest;
        boolean isDesign = tab == 0;
        visible(tabs, !preview);
        visible(designPage, isDesign || preview);
        visible(hudOverlay, isDesign && !preview);
        hudOverlay.show(document.objects(), selected,
                isDesign && !preview && !readOnly && Game3DNativeDocument.isPositionedHud(armedShape),
                isDesign && !preview && !readOnly);
        visible(eventPage, tab == 1 && !preview);
        visible(objectPage, tab == 2 && !preview);
        visible(paletteScroll, paletteOpen && !fullscreen && !preview);
        showPropertiesOverlay(propertiesOpen && isDesign && !preview && !fullscreen);
        // As in the 2D editor, the palette toggle lives in the lower Canvas Tools popup.
        visible(canvasTools, !preview);
        // Like the 2D file-name card, the selector occupies the leading weighted dock space.
        sceneSelector.setEnabled(!preview && !readOnly);
        sceneSelector.setAlpha(preview ? 0f : 1f);
        sceneSelector.setImportantForAccessibility(preview
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        play.setText(preview ? "Voltar à edição" : "Testar");
        play.setIconResource(preview ? 0 : R.drawable.ic_mtrl_run);
        play.setEnabled(ready);
        canvasTools.setEnabled(ready);
        if (topUndo != null) {
            topUndo.setVisible(isDesign && !preview);
            topUndo.setEnabled(!readOnly && document.canUndo());
        }
        if (topRedo != null) {
            topRedo.setVisible(isDesign && !preview);
            topRedo.setEnabled(!readOnly && document.canRedo());
        }
        if (topSave != null) topSave.setEnabled(!preview && !readOnly && savePath != null);
        if (topPreview != null) {
            topPreview.setEnabled(ready && !readOnly);
            topPreview.setTitle(preview ? R.string.game_3d_native_exit_preview : R.string.game_3d_native_preview);
        }
        if (sharedPalette != null) sharedPalette.setPaletteItemsEnabled(
                ready && !readOnly && !waitingDrop && !preview);
    }

    private void showPropertiesOverlay(boolean shown) {
        if (propertiesShown == shown) return;
        propertiesShown = shown;
        railScroll.animate().cancel();
        if (shown) railScroll.setVisibility(View.VISIBLE);
        float translation = shown ? 0f : dp(170);
        railScroll.animate().translationY(translation).setDuration(200L)
                .withEndAction(() -> {
                    if (!propertiesShown) railScroll.setVisibility(View.INVISIBLE);
                }).start();
    }

    private EditText input(LinearLayout parent, String label, String value, boolean numeric, boolean enabled) {
        EditText input = new androidx.appcompat.widget.AppCompatEditText(activity);
        input.setSingleLine();
        input.setContentDescription(label);
        input.setMinHeight(dp(44));
        input.setTextSize(numeric ? 14 : 16);
        if (numeric) {
            input.setInputType(InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        }
        input.setEnabled(enabled);
        input.setText(value);
        parent.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return input;
    }

    private MaterialButton command(LinearLayout parent, String label, Runnable click) {
        MaterialButton button = new MaterialButton(activity);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setMinHeight(dp(44));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setPaddingRelative(dp(8), button.getPaddingTop(), dp(8), button.getPaddingBottom());
        button.setOnClickListener(view -> click.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                parent.getOrientation() == LinearLayout.VERTICAL ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getOrientation() == LinearLayout.HORIZONTAL) params.setMarginEnd(dp(4));
        parent.addView(button, params);
        return button;
    }

    private TextView text(LinearLayout parent, String label) {
        MaterialTextView view = new MaterialTextView(activity);
        view.setText(label);
        view.setTextSize(13);
        view.setPadding(0, dp(3), 0, dp(3));
        parent.addView(view);
        return view;
    }

    private void section(LinearLayout parent, String label) {
        TextView text = text(parent, label);
        text.setTypeface(text.getTypeface(), Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(text, true);
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void message(String text) { Toast.makeText(activity, text, Toast.LENGTH_SHORT).show(); }
    private static void visible(View view, boolean shown) { view.setVisibility(shown ? View.VISIBLE : View.GONE); }
}
