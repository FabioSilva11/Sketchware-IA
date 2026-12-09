package pro.sketchware.activities.game3d;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.besome.sketch.beans.BlockBean;
import com.besome.sketch.editor.logic.BlockPane;
import com.besome.sketch.editor.logic.LogicTopMenu;
import com.besome.sketch.editor.logic.PaletteBlock;
import com.besome.sketch.editor.logic.PaletteSelector;
import com.besome.sketch.editor.view.ViewDummy;
import com.besome.sketch.editor.view.ViewLogicEditor;
import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import pro.sketchware.R;
import pro.sketchware.editor.BlockMenuItem;
import pro.sketchware.editor.BlockView;

/** Adapts Sketchware's native logic workspace to the typed, event-connected 3D program. */
public final class Game3DNativeBlocksActivity extends BaseAppCompatActivity {
    public static final String EXTRA_PROGRAM = "program", EXTRA_OBJECTS = "objects", EXTRA_EVENT = "event";
    public static final String EXTRA_CHARACTER_ID = "character_id";
    private static final String DRAFT = "3d_workbench_native_block_draft";
    private static final int NONE = -1, MAX_EDITABLE = 384;
    private static final Gson GSON = new Gson();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hold = this::startDrag;
    private final int[] previewPos = new int[2];
    private final Map<Integer, String> objectNames = new LinkedHashMap<>();
    private final Map<Integer, String> objectShapes = new LinkedHashMap<>();
    private final Map<String, Integer> otherRoots = new LinkedHashMap<>();
    private final List<Game3DBlockAstCodec.NativeBlock> otherBlocks = new ArrayList<>();
    private Game3DBlockAstCodec.Workspace original;
    private Game3DBlockCatalog.EventDef event;
    private ViewLogicEditor workspaceView;
    private BlockPane pane;
    private ViewDummy dummy;
    private PaletteBlock palette;
    private PaletteSelector categories;
    private LinearLayout palettePanel, paletteArea;
    private FloatingActionButton paletteButton;
    private LogicTopMenu dragMenu;
    private boolean paletteOpen, moved, dragging;
    private float downX, downY, lastX, lastY;
    private int slop;
    private BlockView source;

    @Override public void onCreate(@Nullable Bundle state) {
        setTheme(R.style.Theme_SketchwarePro_SmallToolbar);
        enableEdgeToEdgeNoContrast();
        super.onCreate(state);
        String eventId = getIntent().getStringExtra(EXTRA_EVENT);
        event = eventId == null ? Game3DBlockCatalog.findEvent("start") : Game3DBlockCatalog.findEvent(eventId);
        if (event == null) {
            toast("Evento 3D desconhecido.");
            finish();
            return;
        }
        Game3DBlockAstCodec.Workspace draft;
        try {
            String json = getIntent().getStringExtra(EXTRA_PROGRAM);
            original = Game3DBlockAstCodec.decode(json == null ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject());
            draft = state != null && state.containsKey(DRAFT)
                    ? GSON.fromJson(state.getString(DRAFT), Game3DBlockAstCodec.Workspace.class) : original;
            readObjectNames(getIntent().getStringExtra(EXTRA_OBJECTS));
        } catch (RuntimeException invalid) {
            toast("Não foi possível abrir os blocos desta cena.");
            finish();
            return;
        }
        setContentView(R.layout.logic_editor);
        View rootLayout = findViewById(R.id.layout);
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        workspaceView = findViewById(R.id.editor);
        pane = workspaceView.getBlockPane();
        pane.isGameMode = true;
        dummy = findViewById(R.id.dummy);
        dummy.setDummyVisibility(View.GONE);
        categories = findViewById(R.id.palette_selector);
        palette = findViewById(R.id.palette_block);
        palettePanel = findViewById(R.id.layout_palette);
        paletteArea = findViewById(R.id.area_palette);
        paletteButton = findViewById(R.id.fab_toggle_palette);
        dragMenu = findViewById(R.id.top_menu);
        dragMenu.setVisibility(View.GONE);
        dragMenu.setTranslationY(0);
        dragMenu.findViewById(R.id.layout_copy).setVisibility(View.GONE);
        dragMenu.findViewById(R.id.layout_detail).setVisibility(View.GONE);
        dragMenu.findViewById(R.id.layout_favorite).setVisibility(View.GONE);
        findViewById(R.id.right_drawer).setVisibility(View.GONE);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle("Blocos 3D");
        toolbar.setSubtitle(event.title());
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        toolbar.getMenu().add("Aplicar")
                .setIcon(R.drawable.ic_check)
                .setOnMenuItemClickListener(item -> { saveProgram(); return true; })
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { requestClose(); }
        });
        slop = ViewConfiguration.get(this).getScaledTouchSlop();
        render(draft);
        setupPalette();
        paletteButton.setOnClickListener(v -> setPaletteOpen(!paletteOpen, true));
        findViewById(R.id.search_header).setOnClickListener(v -> categories.showSearchDialog());
        configurePalette(getResources().getConfiguration().orientation);
        setPaletteOpen(draft.eventRoots().getOrDefault(event.id(), NONE) == NONE, false);
    }

    private void readObjectNames(String json) {
        if (json == null) return;
        JsonElement data = JsonParser.parseString(json);
        if (data.isJsonArray()) {
            for (JsonElement row : data.getAsJsonArray()) {
                if (!row.isJsonObject()) continue;
                JsonObject object = row.getAsJsonObject();
                if (!object.has("id") || !object.has("name")) continue;
                int id = object.get("id").getAsInt();
                if (id > 0) {
                    objectNames.put(id, object.get("name").getAsString());
                    JsonElement shape = object.get("shape");
                    if (shape != null && shape.isJsonPrimitive() && shape.getAsJsonPrimitive().isString()) {
                        objectShapes.put(id, shape.getAsString());
                    } else objectShapes.remove(id);
                }
            }
        } else if (data.isJsonObject()) {
            for (var row : data.getAsJsonObject().entrySet()) {
                if (Game3DBlockCatalog.ArgumentKind.OBJECT_ID.acceptsNativeLiteral(row.getKey()) && row.getValue().isJsonPrimitive()) {
                    objectNames.put(Integer.parseInt(row.getKey()), row.getValue().getAsString());
                }
            }
        }
    }

    private void render(Game3DBlockAstCodec.Workspace state) {
        BlockView hat = new BlockView(this, 0, event.title(), "h", "", event.id(),
                MaterialColors.harmonizeWithPrimary(this, 0xFFE1A91A));
        pane.d = hat;
        pane.a(hat, 0, 0);
        hat.setX(dp(8));
        hat.setY(dp(8));
        otherRoots.putAll(state.eventRoots());
        int current = otherRoots.getOrDefault(event.id(), NONE);
        otherRoots.remove(event.id());
        Map<Integer, Game3DBlockAstCodec.NativeBlock> remaining = new LinkedHashMap<>();
        for (var block : state.blocks()) {
            int id = Integer.parseInt(block.id());
            remaining.put(id, block);
            pane.g = Math.max(pane.g, id + 1);
        }
        Map<Integer, Game3DBlockAstCodec.NativeBlock> lane = new LinkedHashMap<>();
        transferLane(current, remaining, lane);
        otherBlocks.addAll(remaining.values());
        for (var entry : lane.entrySet()) {
            var bean = entry.getValue();
            var currentDef = Game3DBlockCatalog.find(bean.opCode());
            boolean retired = Game3DBlockCatalog.isRetired(bean.opCode());
            BlockView block = new BlockView(this, entry.getKey(), retired ? currentDef.spec() : bean.spec(),
                    bean.type(), "", bean.opCode(),
                    MaterialColors.harmonizeWithPrimary(this, retired ? currentDef.color() : bean.color()));
            pane.a(block, 0, 0);
            bindWorkspace(block);
        }
        for (var entry : lane.entrySet()) {
            var bean = entry.getValue();
            BlockView block = pane.a(entry.getKey());
            for (int i = 0; i < bean.parameters().size(); i++) {
                View slot = argumentView(block, i);
                String value = bean.parameters().get(i);
                if (slot instanceof BlockMenuItem menu) {
                    if (reporterReference(bean, i)) {
                        BlockView reporter = pane.a(Integer.parseInt(value.substring(1)));
                        if (reporter != null) block.a(menu, reporter);
                    } else {
                        setLiteral(block, i, menu, value);
                    }
                }
            }
            if (bean.nextBlock() != NONE) block.b(pane.a(bean.nextBlock()));
            if (bean.subStack1() != NONE) block.e(pane.a(bean.subStack1()));
            if (bean.subStack2() != NONE) block.f(pane.a(bean.subStack2()));
            block.o();
        }
        if (current != NONE) hat.b(pane.a(current));
        relayout();
        pane.post(this::relayout);
    }

    private static void transferLane(int id, Map<Integer, Game3DBlockAstCodec.NativeBlock> source,
                                     Map<Integer, Game3DBlockAstCodec.NativeBlock> lane) {
        while (id != NONE) {
            var found = source.remove(id);
            if (found == null) break;
            lane.put(id, found);
            transferLane(found.subStack1(), source, lane);
            transferLane(found.subStack2(), source, lane);
            for (int i = 0; i < found.parameters().size(); i++) {
                if (reporterReference(found, i)) {
                    transferLane(Integer.parseInt(found.parameters().get(i).substring(1)), source, lane);
                }
            }
            id = found.nextBlock();
        }
    }

    private static boolean reporterReference(Game3DBlockAstCodec.NativeBlock block, int argument) {
        var def = Game3DBlockCatalog.find("ifElse".equals(block.opCode()) ? "if" : block.opCode());
        if (def == null || argument >= def.arity()) return false;
        var kind = def.arguments().get(argument);
        return (kind == Game3DBlockCatalog.ArgumentKind.BOOLEAN_EXPRESSION
                || kind == Game3DBlockCatalog.ArgumentKind.NUMBER_EXPRESSION)
                && block.parameters().get(argument).startsWith("@");
    }

    private void setupPalette() {
        var catalog = Game3DBlockCatalog.categories();
        int[] ids = new int[catalog.size()], colors = new int[catalog.size()];
        String[] names = new String[catalog.size()];
        for (int i = 0; i < catalog.size(); i++) {
            ids[i] = i;
            names[i] = catalog.get(i).title();
            colors[i] = MaterialColors.harmonizeWithPrimary(this, catalog.get(i).color());
        }
        categories.setOnBlockCategorySelectListener((position, color) -> showCategory(position));
        categories.setCustomPalettes(ids, names, colors);
        showCategory(0);
    }

    private void showCategory(int index) {
        if (index < 0 || index >= Game3DBlockCatalog.categories().size()) return;
        palette.a();
        for (var def : Game3DBlockCatalog.categories().get(index).blocks()) {
            BlockView template = (BlockView) palette.addGameBlock(def.spec(), def.nativeType(), "", def.op(),
                    MaterialColors.harmonizeWithPrimary(this, def.color()));
            template.setContentDescription(spoken(def));
            template.setOnClickListener(v -> tapTemplate(template));
            template.setOnTouchListener(this::touchBlock);
            applyDefaults(template, def);
            template.k();  // Reposition child labels after applying the dropdown widths.
        }
    }

    private String spoken(Game3DBlockCatalog.BlockDef def) {
        if ("add_source".equals(def.op())) return "Add Source";

        return def.spec().replaceAll("%[a-z]+(?:\\.[a-zA-Z0-9]+)?", "valor");
    }

    private void applyDefaults(BlockView block, Game3DBlockCatalog.BlockDef def) {
        for (int i = 0; i < def.arity(); i++) {
            if (argumentView(block, i) instanceof BlockMenuItem menu) {
                String value = def.arguments().get(i).nativeDefault();
                setLiteral(block, i, menu, value);
            }
        }
        block.o();
    }

    private void bindWorkspace(BlockView block) {
        block.setOnTouchListener(this::touchBlock);
        Game3DBlockCatalog.BlockDef def = definition(block);
        if (def != null) block.setContentDescription(spoken(def));
    }

    private static Game3DBlockCatalog.BlockDef definition(BlockView block) {
        return Game3DBlockCatalog.find("ifElse".equals(block.U) ? "if" : block.U);
    }

    private void configurePalette(int orientation) {
        RelativeLayout.LayoutParams frame = (RelativeLayout.LayoutParams) palettePanel.getLayoutParams();
        LinearLayout.LayoutParams area = (LinearLayout.LayoutParams) paletteArea.getLayoutParams();
        LinearLayout.LayoutParams fab = (LinearLayout.LayoutParams) paletteButton.getLayoutParams();
        boolean landscape = orientation == Configuration.ORIENTATION_LANDSCAPE;
        palettePanel.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        frame.width = landscape ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        frame.height = landscape ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        frame.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        frame.removeRule(RelativeLayout.ALIGN_PARENT_END);
        frame.addRule(landscape ? RelativeLayout.ALIGN_PARENT_END : RelativeLayout.ALIGN_PARENT_BOTTOM);
        area.width = landscape ? dp(320) : ViewGroup.LayoutParams.MATCH_PARENT;
        area.height = landscape ? ViewGroup.LayoutParams.MATCH_PARENT : dp(240);
        fab.gravity = Gravity.BOTTOM | Gravity.END;
        palettePanel.setLayoutParams(frame);
        paletteArea.setLayoutParams(area);
        paletteButton.setLayoutParams(fab);
    }

    private void setPaletteOpen(boolean opened, boolean animate) {
        paletteOpen = opened;
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        float x = !opened && landscape ? dp(320) : 0;
        float y = !opened && !landscape ? dp(240) : 0;
        palettePanel.animate().cancel();
        if (animate) palettePanel.animate().translationX(x).translationY(y).setDuration(200).start();
        else {
            palettePanel.setTranslationX(x);
            palettePanel.setTranslationY(y);
        }
        paletteButton.setContentDescription(opened ? "Fechar paleta de blocos" : "Abrir paleta de blocos");
    }

    @Override public void onConfigurationChanged(@NonNull Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (palettePanel != null) {
            clearDrag(true);
            configurePalette(configuration.orientation);
            setPaletteOpen(paletteOpen, false);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private boolean touchBlock(View view, MotionEvent motion) {
        if (!(view instanceof BlockView selected)) return false;
        lastX = motion.getRawX();
        lastY = motion.getRawY();
        switch (motion.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                source = selected;
                moved = false;
                downX = lastX;
                downY = lastY;
                ui.postDelayed(hold, Math.max(120, ViewConfiguration.getLongPressTimeout() / 2));
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) updateDrag();
                else if (Math.hypot(lastX - downX, lastY - downY) > slop) {
                    moved = true;
                    ui.removeCallbacks(hold);
                }
                return true;
            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(hold);
                if (dragging) finishDrag();
                else if (!moved) {
                    if (selected.getBlockType() == 1) selected.performClick();
                    else tapArgument(selected, motion.getX(), motion.getY());
                }
                source = null;
                return true;
            case MotionEvent.ACTION_CANCEL:
                clearDrag(true);
                return false;
            default:
                return true;
        }
    }

    private void startDrag() {
        if (source == null || source.ea || moved || !roomFor(source)) return;
        dragging = true;
        ViewParent parent = source.getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        workspaceView.setScrollEnabled(false);
        palette.setDragEnabled(false);
        dummy.a(source);
        if (source.getBlockType() == 1) setPaletteOpen(false, true);
        else {
            pane.a(source, View.GONE);
            dragMenu.setVisibility(View.VISIBLE);
        }
        pane.a(source);
        // A snap candidate must belong to the active event and more specifically accept this reporter.
        var owned = source.getBlockType() == 0 ? source.getAllChildren() : List.<BlockView>of();
        pane.e.removeIf(entry -> !allowsSnap(source, (View) entry[1], owned));
        updateDrag();
    }

    private boolean allowsSnap(BlockView moving, View candidate, List<BlockView> owned) {
        BlockView host = candidate instanceof BlockMenuItem slot ? slot.E
                : candidate instanceof BlockView block ? block : null;
        if (host == null || owned.contains(host) || host.p() != pane.getRoot()) return false;
        if (!moving.fa) return candidate instanceof BlockView target && !target.fa;
        if (!(candidate instanceof BlockMenuItem slot)) return false; // Do not silently detach a previous reporter.
        var sourceDef = definition(moving);
        var targetDef = definition(host);
        int index = argumentIndex(host, slot);
        return sourceDef != null && targetDef != null && index >= 0 && index < targetDef.arity()
                && targetDef.arguments().get(index).acceptsReporter(sourceDef.result());
    }

    private void updateDrag() {
        if (source == null) return;
        dummy.a(source, lastX, lastY, downX, downY, 0f, 0f);
        dummy.a(previewPos);
        boolean overDelete = source.getBlockType() == 0 && dragMenu.isInsideDeleteArea(lastX, lastY);
        dragMenu.setDeleteActive(overDelete);
        if (overDelete || !workspaceView.hitTest(lastX, lastY)) {
            pane.f = null;
            pane.d();
        } else {
            pane.c(source, previewPos[0], previewPos[1]);
        }
        dummy.setAllow(overDelete || pane.getNearestTarget() != null);
    }

    private void finishDrag() {
        updateDrag();
        BlockView moving = source;
        boolean wasPalette = moving.getBlockType() == 1;
        if (!wasPalette && dragMenu.isDeleteActive) {
            pane.b(moving);
            clearDrag(false);
            relayout();
            return;
        }
        if (pane.getNearestTarget() != null) {
            if (wasPalette) {
                BlockView inserted = pane.a(moving, previewPos[0], previewPos[1], false);
                bindWorkspace(inserted);
                applyDefaults(inserted, definition(inserted));
            } else {
                pane.a(moving, View.VISIBLE);
                pane.c(moving);
                pane.a(moving, previewPos[0], previewPos[1], true);
            }
            clearDrag(false);
            relayout();
        } else {
            clearDrag(true);
        }
    }

    private void clearDrag(boolean restore) {
        ui.removeCallbacks(hold);
        if (!dragging) { source = null; return; }
        if (source != null) {
            if (restore && source.getBlockType() == 0) pane.a(source, View.VISIBLE);
            ViewParent parent = source.getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        }
        source = null;
        dragging = false;
        pane.c();
        dragMenu.setDeleteActive(false);
        dragMenu.setVisibility(View.GONE);
        dummy.setAllow(false);
        dummy.setDummyVisibility(View.GONE);
        workspaceView.setScrollEnabled(true);
        palette.setDragEnabled(true);
    }

    private boolean roomFor(BlockView block) {
        if (block.getBlockType() != 1 || pane.getChildCount() + otherBlocks.size() < MAX_EDITABLE) return true;
        toast("Limite de blocos atingido.");
        return false;
    }

    private void tapTemplate(BlockView template) {
        var def = definition(template);
        if (def == null || !roomFor(template)) return;
        if (def.result() != Game3DBlockCatalog.ResultKind.STATEMENT) {
            toast("Arraste o bloco até uma entrada compatível.");
            return;
        }
        BlockView appended = pane.a(template, 0, 0);
        bindWorkspace(appended);
        applyDefaults(appended, def);
        pane.getRoot().h().b(appended);
        relayout();
        setPaletteOpen(false, true);
    }

    private void tapArgument(BlockView block, float x, float y) {
        var def = definition(block);
        if (def == null) return;
        if ("add_source".equals(def.op()) && argumentView(block, 0) instanceof BlockMenuItem code) {
            editArgument(block, 0, code, Game3DBlockCatalog.ArgumentKind.CODE_SOURCE);
            return;
        }
        for (int i = 0; i < def.arity(); i++) {
            if (argumentView(block, i) instanceof BlockMenuItem menu && x >= menu.getX()
                    && x <= menu.getX() + menu.getWidth() && y >= menu.getY() && y <= menu.getY() + menu.getHeight()) {
                editArgument(block, i, menu, def.arguments().get(i));
                return;
            }
        }
    }

    private void editArgument(BlockView block, int index, BlockMenuItem menu, Game3DBlockCatalog.ArgumentKind kind) {
        if (kind == Game3DBlockCatalog.ArgumentKind.CODE_SOURCE) {
            var targets = objectNames.entrySet().stream()
                    .filter(entry -> acceptsObject("move_xyz", entry.getKey()))
                    .map(entry -> new GameSourceDialog.Target(entry.getKey(), entry.getValue())).toList();
            var worldIds = new java.util.HashSet<Integer>();
            for (var entry : objectNames.keySet()) if (acceptsObject("move_xyz", entry)) worldIds.add(entry);
            GameSourceDialog.showBlock(this, literal(menu), targets, code -> {
                GameSource3d.compile(code, worldIds);
                changeLiteral(block, index, menu, code);
            });
            return;
        }
        if (kind == Game3DBlockCatalog.ArgumentKind.OBJECT_ID) {
            var def = definition(block);
            if (Game3DBlockCatalog.isRetired(def.op())) {
                toast("Bloco legado. Remova-o e componha a lógica com os blocos atuais.");
                return;
            }
            String shape = Game3DBlockCatalog.requiredObjectShape(def.op());
            List<Integer> ids = objectNames.keySet().stream().filter(id -> acceptsObject(def.op(), id)).toList();
            if (ids.isEmpty()) {
                toast(switch (shape == null ? "" : shape) {
                    case "hud_joystick" -> "Adicione um Joystick à cena primeiro.";
                    case "hud_button" -> "Adicione um Botão à cena primeiro.";
                    case "character" -> "Adicione um Personagem à cena primeiro.";
                    default -> "Adicione um objeto à cena primeiro.";
                });
                return;
            }
            String[] labels = ids.stream().map(id -> objectNames.get(id) + " (#" + id + ")").toArray(String[]::new);
            new MaterialAlertDialogBuilder(this).setTitle(objectSelectionLabel(shape))
                    .setItems(labels, (dialog, position) ->
                    changeLiteral(block, index, menu, Integer.toString(ids.get(position)))).show();
            return;
        }
        if (kind == Game3DBlockCatalog.ArgumentKind.BOOLEAN_EXPRESSION || kind == Game3DBlockCatalog.ArgumentKind.BOOLEAN_LITERAL) {
            new MaterialAlertDialogBuilder(this).setTitle("Valor lógico")
                    .setItems(new String[]{"Verdadeiro", "Falso"}, (dialog, position) -> {
                        String value = position == 0 ? "true" : "false";
                        if (kind == Game3DBlockCatalog.ArgumentKind.BOOLEAN_LITERAL) {
                            changeLiteral(block, index, menu, value);
                        } else {
                            if (pane.getChildCount() + otherBlocks.size() >= MAX_EDITABLE) {
                                toast("Limite de blocos atingido.");
                                return;
                            }
                            var def = Game3DBlockCatalog.find("boolean");
                            BlockView reporter = new BlockView(this, pane.g++, def.spec(), def.nativeType(), "",
                                    def.op(), MaterialColors.harmonizeWithPrimary(this, def.color()));
                            pane.a(reporter, 0, 0);
                            bindWorkspace(reporter);
                            if (argumentView(reporter, 0) instanceof BlockMenuItem literal) setLiteral(reporter, 0, literal, value);
                            reporter.o();
                            block.a(menu, reporter);
                            relayout();
                        }
                    }).show();
            return;
        }
        EditText input = new EditText(this);
        boolean variable = kind == Game3DBlockCatalog.ArgumentKind.VARIABLE_NAME;
        input.setInputType(variable ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS :
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setSingleLine(true);
        input.setText(literal(menu));
        input.selectAll();
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(dp(24), 0, dp(24), 0);
        holder.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(variable ? "Nome da variável" : "Valor numérico")
                .setView(holder).setNegativeButton("Cancelar", null).setPositiveButton("Aplicar", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString().trim();
            if (!variable) value = value.replace(',', '.');
            if (!kind.acceptsNativeLiteral(value)) { input.setError("Valor inválido."); return; }
            changeLiteral(block, index, menu, value);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private static View argumentView(BlockView block, int index) {
        for (View child : block.V) {
            if (child instanceof BlockMenuItem || child instanceof BlockView) {
                if (index-- == 0) return child;
            }
        }
        return null;
    }

    private static int argumentIndex(BlockView host, View slot) {
        int index = 0;
        for (View child : host.V) {
            if (child == slot) return index;
            if (child instanceof BlockMenuItem || child instanceof BlockView) index++;
        }
        return NONE;
    }

    private String literal(BlockMenuItem menu) {
        return menu.U == null ? "" : menu.U.toString();
    }

    private boolean acceptsObject(String op, int id) {
        return objectNames.containsKey(id) && Game3DBlockCatalog.acceptsObjectShape(op, objectShapes.get(id));
    }

    private String objectSelectionLabel(String requiredShape) {
        return switch (requiredShape == null ? "" : requiredShape) {
            case "hud_joystick" -> "Selecionar joystick";
            case "hud_button" -> "Selecionar botão";
            case "character" -> "Selecionar personagem";
            default -> getString(R.string.game_3d_block_select_object);
        };
    }

    private void setLiteral(BlockView block, int index, BlockMenuItem menu, String value) {
        var def = definition(block);
        String display = value;
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.OBJECT_ID) {
            String shape = Game3DBlockCatalog.requiredObjectShape(def.op());
            if (Game3DBlockCatalog.ArgumentKind.OBJECT_ID.acceptsNativeLiteral(value)) {
                int id = Integer.parseInt(value);
                display = acceptsObject(def.op(), id) ? objectNames.get(id) : "Objeto indisponível";
            } else display = objectSelectionLabel(shape);
        }
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.CODE_SOURCE) {
            display = value.isBlank() ? "Editar código" : "Código definido";
        }
        menu.setArgValue(display);
        // BlockMenuItem normally reads back its displayed label. Serialization below reads this typed value.
        menu.U = value;
    }

    private void changeLiteral(BlockView block, int index, BlockMenuItem menu, String value) {
        setLiteral(block, index, menu, value);
        block.o();
        relayout();
    }

    private void relayout() {
        pane.getRoot().k();
        pane.b();
        pane.requestLayout();
    }

    private Game3DBlockAstCodec.Workspace snapshot() {
        Map<String, Integer> roots = new LinkedHashMap<>(otherRoots);
        if (pane.getRoot().ha != NONE) roots.put(event.id(), pane.getRoot().ha);
        List<Game3DBlockAstCodec.NativeBlock> all = new ArrayList<>(otherBlocks);
        BlockView first = pane.a(pane.getRoot().ha);
        if (first != null) for (BlockView block : first.getAllChildren()) {
            BlockBean bean = block.getBean();
            List<String> values = new ArrayList<>();
            for (View child : block.V) {
                if (child instanceof BlockMenuItem menu) values.add(literal(menu));
                else if (child instanceof BlockView reporter) values.add("@" + reporter.getTag());
            }
            all.add(new Game3DBlockAstCodec.NativeBlock(bean.id, bean.opCode, bean.spec, bean.type,
                    definition(block).color(), values, bean.nextBlock, bean.subStack1, bean.subStack2));
        }
        return new Game3DBlockAstCodec.Workspace(roots, all);
    }

    private void saveProgram() {
        clearDrag(true);
        try {
            var workspace = snapshot();
            for (var block : workspace.blocks()) {
                var def = Game3DBlockCatalog.find("ifElse".equals(block.opCode()) ? "if" : block.opCode());
                String requiredShape = Game3DBlockCatalog.requiredObjectShape(def.op());
                for (int i = 0; i < def.arity(); i++) {
                    var kind = def.arguments().get(i);
                    if (kind != Game3DBlockCatalog.ArgumentKind.OBJECT_ID) continue;
                    String value = block.parameters().get(i);
                    if (!kind.acceptsNativeLiteral(value) || !acceptsObject(def.op(), Integer.parseInt(value))) {
                        throw new IllegalArgumentException(objectSelectionLabel(requiredShape) + " nesta cena.");
                    }
                }
            }
            JsonObject program = Game3DBlockAstCodec.encode(workspace);
            String serialized = program.toString();
            if (serialized.length() > 180_000) throw new IllegalArgumentException("Programa de blocos grande demais.");
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_PROGRAM, serialized));
            finish();
        } catch (RuntimeException invalid) {
            new MaterialAlertDialogBuilder(this).setTitle("Revise os blocos")
                    .setMessage(invalid.getMessage() == null ? "Confira os encaixes e os valores." : invalid.getMessage())
                    .setPositiveButton("Voltar aos blocos", null).show();
        }
    }

    private void requestClose() {
        if (dragging) { clearDrag(true); return; }
        if (paletteOpen) { setPaletteOpen(false, true); return; }
        try {
            if (Game3DBlockAstCodec.encode(snapshot()).equals(Game3DBlockAstCodec.encode(original))) {
                finish();
                return;
            }
        } catch (RuntimeException incompleteDraft) {
            // Incomplete native inputs are still edits; allow the user to stay or explicitly discard.
        }
        new MaterialAlertDialogBuilder(this).setTitle("Descartar alterações?")
                .setNegativeButton("Continuar editando", null)
                .setPositiveButton("Descartar", (dialog, which) -> finish()).show();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle state) {
        if (pane != null) {
            clearDrag(true);
            state.putString(DRAFT, GSON.toJson(snapshot()));
        }
        super.onSaveInstanceState(state);
    }

    @Override public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    private int dp(int amount) { return Math.round(amount * getResources().getDisplayMetrics().density); }
}
