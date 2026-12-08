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
    private boolean moveMode, moveSnap = true;
    private String documentId = UUID.randomUUID().toString();
    private String viewportMoveMode;
    private boolean propertiesOpen, propertiesShown;
    private int selected, tab;
    private String armedShape;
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
        stage = activity.findViewById(R.id.godot_fragment_container);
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
        play = command(dock, "Testar", () -> setPreview(!(playing || previewRequest)));
        play.setIconResource(R.drawable.ic_mtrl_run);

        sharedPalette = new GamePaletteView(activity);
        sharedPalette.setSections(Game3DPaletteCatalog.sections());
        sharedPalette.setPaletteListener(this::arm);
        palette.addView(sharedPalette, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        quickProperties = Game3DNativeQuickProperties.mount(rail, new Game3DNativeQuickProperties.Callbacks() {
            @Override public List<JsonObject> objects() { return document.objects(); }
            @Override public void selectObject(int id) { select(id); }
            @Override public String sceneTitle() { return activity.currentSceneTitle(); }
            @Override public boolean supportsEvent(int id, String event) { return id == 0 && !readOnly; }
            @Override public void openEvent(int id, String event) { if (id == 0) activity.openBlocks(event); }
            @Override public void inspect(int id, Game3DNativeQuickProperties.Field field) {
                showPropertyDialog(id, field);
            }
            @Override public void focusObject(int id) {
                select(id);
                if (selected == id && ready) bridge.command("focus", "");
            }
            @Override public boolean canDuplicate(int id) { return editableObject(id); }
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
            setPreview(!preview);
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
        Game3DNativeEventsPane.render(eventRows, activity.currentSceneTitle(), document.getProgram(),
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
        clearPlacement();
        try {
            JsonElement parsed = JsonParser.parseString(coordinatesJson);
            if (!parsed.isJsonArray() || parsed.getAsJsonArray().size() != 3) return;
            JsonArray coords = parsed.getAsJsonArray();
            for (JsonElement value : coords) if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return;
            double x = coords.get(0).getAsDouble(), y = coords.get(1).getAsDouble(), z = coords.get(2).getAsDouble();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
            int id = document.insert(shape, Math.rint(x), Math.rint(y), Math.rint(z));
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

    private boolean canMoveNow() {
        return ready && mounted && moveMode && !readOnly && !playing && !previewRequest
                && tab == 0 && armedShape == null;
    }

    private void syncMoveMode() {
        if (!ready) return;
        String next = canMoveNow() ? (moveSnap ? "snap" : "free") : "off";
        if (next.equals(viewportMoveMode)) return;
        viewportMoveMode = next;
        // Invalidate any queued release from before a mode/context change.
        publish();
        bridge.command("move", next);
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

    private void arm(String shape) {
        if (!ready || readOnly || playing || waitingDrop) return;
        armedShape = shape;
        waitingDrop = false;
        gestureEpoch++;
        bridge.command("arm", "true");
        message("Toque no cenário para inserir " + SHAPES.get(shape) + ".");
        sync();
    }

    private boolean handleStageDrag(View view, DragEvent event) {
        if (readOnly || !ready || playing || !(event.getLocalState() instanceof String shape)
                || !SHAPES.containsKey(shape)) return false;
        if (event.getAction() == DragEvent.ACTION_DRAG_STARTED) return !waitingDrop;
        if (event.getAction() != DragEvent.ACTION_DROP) return true;
        if (waitingDrop || view.getWidth() == 0 || view.getHeight() == 0) return false;
        clearPlacement();
        double x = event.getX() / view.getWidth(), y = event.getY() / view.getHeight();
        if (!(x >= 0 && x < 1 && y >= 0 && y < 1)) return false;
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

    private void clearPlacement() {
        if (armedShape == null) return;
        armedShape = null;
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
        entries.add(0, 1, 0, "Mostrar grade").setIcon(R.drawable.ic_mtrl_grid).setCheckable(true).setChecked(grid);
        entries.add(0, 2, 0, "Vista do cenário").setIcon(R.drawable.ic_mtrl_camera);
        entries.add(0, 3, 0, "Centralizar no objeto").setIcon(R.drawable.ic_mtrl_center).setEnabled(selected != 0);
        entries.add(4, 5, 4, R.string.game_engine_toggle_inspector).setIcon(R.drawable.ic_mtrl_tune)
                .setCheckable(true).setChecked(propertiesOpen && !fullscreen);
        entries.add(4, 6, 5, R.string.game_engine_toggle_palette).setIcon(R.drawable.ic_mtrl_palette)
                .setCheckable(true).setChecked(paletteScroll.getVisibility() == View.VISIBLE);
        entries.add(0, 4, 6, fullscreen ? "Restaurar painéis" : "Ampliar cena").setIcon(R.drawable.ic_mtrl_blueprint);
        entries.add(0, 7, 7, "Mover nos eixos").setCheckable(true).setChecked(moveMode)
                .setEnabled(!readOnly && tab == 0);
        entries.add(0, 8, 8, "Snap de movimento (0,25)").setCheckable(true).setChecked(moveSnap)
                .setEnabled(!readOnly && tab == 0);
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
                        clearPlacement();
                        message("Selecione um objeto e arraste uma das setas.");
                    }
                }
                case 8 -> {
                    if (readOnly || tab != 0) return false;
                    moveSnap = !moveSnap;
                }
                default -> { return false; }
            }
            sync();
            return true;
        });
        menu.show();
    }

    private void chooseView() {
        if (!ready || playing) return;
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
        if (selected != 0 && document.getObject(selected) == null) {
            selected = 0;
            propertiesOpen = false;
        }
        renderProperties();
        if (tab == 2) renderObjects();
        publish();
        sync();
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
        String title = switch (field) {
            case NAME -> "Nome";
            case POSITION_AND_SIZE -> "Posição e tamanho";
            case TRANSFORM -> "Transformação";
            case ROTATION -> "Rotação";
            case SCALE -> "Escala";
            case STATE -> "Estado do objeto";
            case COMPONENT -> null;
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
        CheckBox active = state ? check(body, "Ativo", node.get("active").getAsBoolean(), editable) : null;
        CheckBox locked = state ? check(body, "Bloquear", node.get("locked").getAsBoolean(), !readOnly) : null;
        if (editable && field == Game3DNativeQuickProperties.Field.TRANSFORM) {
            builder.setNeutralButton("Redefinir", null);
        }
        if (editable || state && !readOnly) builder.setPositiveButton("Aplicar", null);
        var dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            var reset = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
            if (reset != null) reset.setOnClickListener(view -> {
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
                        patch.addProperty("active", active.isChecked());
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
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle("Excluir objeto")
                .setMessage("Excluir " + node.get("name").getAsString() + " e seus objetos filhos?")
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
            topPreview.setEnabled(ready);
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
