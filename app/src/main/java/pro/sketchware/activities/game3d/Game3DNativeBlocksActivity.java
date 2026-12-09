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
import android.view.WindowManager;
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

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import pro.sketchware.R;
import pro.sketchware.editor.BlockMenuItem;
import pro.sketchware.editor.BlockView;

/** Adapts Sketchware's native logic workspace to the typed, event-connected 3D program. */
public final class Game3DNativeBlocksActivity extends BaseAppCompatActivity {
    public static final String EXTRA_PROGRAM = "program", EXTRA_OBJECTS = "objects", EXTRA_EVENT = "event";
    public static final String EXTRA_SCENES = "game3d_block_scenes";
    public static final String EXTRA_CHARACTER_ID = "character_id";
    public static final String EXTRA_DRAFT_PROJECT = "draft_project", EXTRA_DRAFT_SCENE = "draft_scene";
    public static final String EXTRA_DRAFT_BASE = "draft_base", EXTRA_DRAFT_GENERATION = "draft_generation";
    private static final String DRAFT = "3d_workbench_native_block_draft";
    private static final int MAX_TRANSFER = 180_000, MAX_OBJECT_SUMMARY = 60_000, MAX_SCENE_SUMMARY = 16_384;
    private static final long CHECKPOINT_DEBOUNCE_MS = 350L, CHECKPOINT_PAUSE_WAIT_MS = 150L;
    private static final int NONE = -1, MAX_EDITABLE = 384;
    private static final Gson GSON = new Gson();
    private static final ExecutorService CHECKPOINT_IO = Executors.newSingleThreadExecutor();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hold = this::startDrag;
    private final Runnable checkpointDebounce = () -> checkpointAsync(null);
    private final int[] previewPos = new int[2];
    private final Map<Integer, String> objectNames = new LinkedHashMap<>();
    private final Map<Integer, String> sceneNames = new LinkedHashMap<>();
    private final Map<Integer, String> objectShapes = new LinkedHashMap<>();
    private final Map<Integer, String> characterAssets = new LinkedHashMap<>();
    private static final java.util.concurrent.Executor CLIP_READS = java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean readingClips;
    private final Map<String, Integer> otherRoots = new LinkedHashMap<>();
    private final List<Game3DBlockAstCodec.NativeBlock> otherBlocks = new ArrayList<>();
    private Game3DBlockAstCodec.Workspace original;
    private JsonObject originalProgram;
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

    private Game3DBlockDraftStore draftStore;
    private Game3DBlockDraftStore.Scope draftScope;
    private String draftBase;
    private volatile String draftGeneration;
    private volatile boolean checkpointWritable;
    private JsonObject lastCheckpointPayload; // initialized before first use; subsequent access is CHECKPOINT_IO only
    private long checkpointRevision;
    private volatile long checkedRevision;
    private long queuedRevision = -1;
    private Future<?> queuedCheckpoint;
    private boolean closingWorkspace, checkpointWarningShown;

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
            String rawObjects = getIntent().getStringExtra(EXTRA_OBJECTS);
            if (json != null && json.length() > MAX_TRANSFER
                    || rawObjects != null && rawObjects.length() > MAX_OBJECT_SUMMARY) {
                throw new IllegalArgumentException("Área de blocos grande demais.");
            }
            originalProgram = json == null ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject();
            original = Game3DBlockAstCodec.decode(originalProgram);
            readObjectNames(rawObjects);
            readSceneNames(getIntent().getStringExtra(EXTRA_SCENES),
                    getIntent().getIntExtra(EXTRA_DRAFT_SCENE, 0));
        } catch (RuntimeException invalid) {
            toast("Não foi possível abrir os blocos desta cena.");
            finish();
            return;
        }
        draft = original;
        var recovered = loadCheckpoint();
        if (recovered != null) {
            draft = recovered;
        } else if (state != null && state.containsKey(DRAFT) && !checkpointWarningShown) {
            // Durable state wins over a potentially older Activity bundle.
            try {
                draft = GSON.fromJson(state.getString(DRAFT), Game3DBlockAstCodec.Workspace.class);
                if (checkpointWritable && state.getBoolean("draft_pending")) checkpointRevision++;
            } catch (RuntimeException invalidState) {
                draft = original;
                    }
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
        if (checkpointRevision > 0) ui.postDelayed(checkpointDebounce, CHECKPOINT_DEBOUNCE_MS);
    }

    @Nullable private Game3DBlockAstCodec.Workspace loadCheckpoint() {
        Intent intent = getIntent();
        if (!intent.hasExtra(EXTRA_DRAFT_PROJECT) && !intent.hasExtra(EXTRA_DRAFT_SCENE)
                && !intent.hasExtra(EXTRA_DRAFT_BASE)) return null; // older caller
        try {
            draftScope = new Game3DBlockDraftStore.Scope(intent.getStringExtra(EXTRA_DRAFT_PROJECT),
                    intent.getIntExtra(EXTRA_DRAFT_SCENE, 0), event.id());
            draftBase = intent.getStringExtra(EXTRA_DRAFT_BASE);
            draftStore = new Game3DBlockDraftStore(getFilesDir().toPath());
            var saved = draftStore.load(draftScope, draftBase);
            if (saved.isEmpty()) {
                checkpointWritable = true;
                return null;
            }
            JsonObject payload = saved.get().workspace();
            var restored = Game3DBlockDraftWorkspace.restore(payload, original, event.id());
            draftGeneration = saved.get().generation();
            lastCheckpointPayload = payload;
            checkpointWritable = true;
            toast("Rascunho de blocos recuperado.");
            return restored;
        } catch (Game3DBlockDraftStore.ConflictException differentBase) {
            checkpointWarning("Rascunho de outra versão preservado. Use ✓ para aplicar os blocos desta versão.");
        } catch (Game3DBlockDraftStore.CorruptException | RuntimeException invalid) {
            checkpointWarning("Não foi possível recuperar o rascunho de blocos. O arquivo foi preservado.");
        } catch (IOException unavailable) {
            checkpointWarning("Não consegui abrir o armazenamento do rascunho. O projeto salvo continua intacto.");
        }
        return null;
    }

    private void markCheckpointDirty() {
        if (!checkpointWritable || closingWorkspace) return;
        checkpointRevision++;
        ui.removeCallbacks(checkpointDebounce);
        ui.postDelayed(checkpointDebounce, CHECKPOINT_DEBOUNCE_MS);
    }

    /** The view snapshot is captured on main. The immutable payload is written on ordered I/O. */
    @Nullable private Future<?> checkpointAsync(@Nullable Consumer<String> completion) {
        boolean terminal = completion != null;
        if (pane == null || !checkpointWritable) {
            if (terminal) completion.accept(null);
            return null;
        }
        long revision = checkpointRevision;
        if (revision <= checkedRevision) {
            if (terminal) completion.accept(draftGeneration);
            return null;
        }
        if (!terminal && queuedRevision == revision && queuedCheckpoint != null && !queuedCheckpoint.isDone()) {
            return queuedCheckpoint;
        }
        final JsonObject payload;
        try {
            payload = Game3DBlockDraftWorkspace.encode(snapshot(), event.id());
        } catch (RuntimeException unavailable) {
            checkpointWarning("Não consegui guardar este rascunho automaticamente. O projeto salvo continua intacto.");
            if (terminal) completion.accept(null);
            return null;
        }
        queuedRevision = revision;
        queuedCheckpoint = CHECKPOINT_IO.submit(() -> {
            String savedGeneration = null;
            try {
                if (checkpointWritable) {
                    if (!payload.equals(lastCheckpointPayload)) {
                        var saved = draftStore.save(draftScope, draftBase, draftGeneration, payload);
                        draftGeneration = saved.generation();
                        lastCheckpointPayload = payload;
                    }
                    savedGeneration = draftGeneration;
                    checkedRevision = revision;
                }
            } catch (Game3DBlockDraftStore.ConflictException | Game3DBlockDraftStore.CorruptException conflict) {
                checkpointWritable = false;
                postCheckpointWarning("Não sobrescrevi o rascunho anterior. O projeto salvo continua intacto.");
            } catch (RuntimeException | IOException error) {
                postCheckpointWarning("Não consegui guardar este rascunho automaticamente. O projeto salvo continua intacto.");
            }
            if (terminal) {
                String generation = savedGeneration;
                ui.post(() -> { if (!isDestroyed()) completion.accept(generation); });
            }
        });
        return queuedCheckpoint;
    }

    private void checkpointWarning(String message) {
        if (!checkpointWarningShown) {
            checkpointWarningShown = true;
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }

    private void postCheckpointWarning(String message) {
        ui.post(() -> { if (!isDestroyed()) checkpointWarning(message); });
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
                    JsonElement asset = object.get("character_asset");
                    if ("character".equals(objectShapes.get(id)) && asset != null && asset.isJsonPrimitive()
                            && asset.getAsJsonPrimitive().isString() && Game3DModelAssets.isAssetId(asset.getAsString())) {
                        characterAssets.put(id, asset.getAsString());
                    } else characterAssets.remove(id);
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

    private void readSceneNames(String json, int currentScene) {
        if (json == null) return;
        if (json.length() > MAX_SCENE_SUMMARY) throw new IllegalArgumentException("Lista de cenas grande demais.");
        var rows = JsonParser.parseString(json).getAsJsonArray();
        if (rows.size() > Game3DSceneCollection.MAX_SCENES) throw new IllegalArgumentException("Lista de cenas inválida.");
        for (var row : rows) {
            var scene = row.getAsJsonObject();
            var rawId = scene.get("id").getAsJsonPrimitive();
            var rawName = scene.get("name").getAsJsonPrimitive();
            if (!rawId.isNumber() || !Game3DBlockCatalog.ArgumentKind.SCENE_ID.acceptsNativeLiteral(rawId.getAsString())
                    || !rawName.isString()) {
                throw new IllegalArgumentException("Cena inválida.");
            }
            int id = rawId.getAsInt();
            if (id == currentScene) continue;
            String name = rawName.getAsString();
            if (name.isBlank() || name.codePointCount(0, name.length()) > 64
                    || sceneNames.putIfAbsent(id, name) != null) {
                throw new IllegalArgumentException("Cena inválida.");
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
        var catalog = Game3DBlockCatalog.categoriesForEvent(event.id());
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
        var catalog = Game3DBlockCatalog.categoriesForEvent(event.id());
        if (index < 0 || index >= catalog.size()) return;
        palette.a();
        for (var def : catalog.get(index).blocks()) {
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
        if ("switch_scene".equals(def.op())) return "trocar para cena";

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
        if (closingWorkspace || !(view instanceof BlockView selected)) return false;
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
        // A typed candidate can be in the event chain or in another free island.
        var owned = source.getBlockType() == 0 ? source.getAllChildren() : List.<BlockView>of();
        pane.e.removeIf(entry -> !allowsSnap(source, (View) entry[1], owned));
        updateDrag();
    }

    private boolean allowsSnap(BlockView moving, View candidate, List<BlockView> owned) {
        BlockView host = candidate instanceof BlockMenuItem slot ? slot.E
                : candidate instanceof BlockView block ? block : null;
        if (host == null || host.getParent() != pane || owned.contains(host) || host == moving) return false;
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
        boolean overCanvas = workspaceView.hitTest(lastX, lastY);
        dragMenu.setDeleteActive(overDelete);
        if (overDelete || !overCanvas) {
            pane.f = null;
            pane.d();
        } else {
            pane.c(source, previewPos[0], previewPos[1]);
        }
        dummy.setAllow(overDelete || overCanvas);
    }

    private void finishDrag() {
        updateDrag();
        BlockView moving = source;
        boolean wasPalette = moving.getBlockType() == 1;
        if (!wasPalette && dragMenu.isDeleteActive) {
            pane.b(moving);
            clearDrag(false);
            relayout();
            markCheckpointDirty();
            return;
        }
        if (workspaceView.hitTest(lastX, lastY)) {
            if (wasPalette) {
                BlockView inserted = pane.a(moving, previewPos[0], previewPos[1], false);
                bindWorkspace(inserted);
                applyDefaults(inserted, definition(inserted));
                clampLooseRoot(inserted);
            } else {
                pane.a(moving, View.VISIBLE);
                pane.c(moving);
                pane.a(moving, previewPos[0], previewPos[1], true);
                clampLooseRoot(moving);
            }
            clearDrag(false);
            relayout();
            markCheckpointDirty();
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
        markCheckpointDirty();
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
        if (kind == Game3DBlockCatalog.ArgumentKind.CLIP_NAME) {
            chooseAnimationClip(block, index, menu);
            return;
        }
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
        if (kind == Game3DBlockCatalog.ArgumentKind.SCENE_ID) {
            if (sceneNames.isEmpty()) {
                toast("Crie outra cena neste projeto primeiro.");
                return;
            }
            var ids = new ArrayList<>(sceneNames.keySet());
            String[] labels = ids.stream().map(id -> sceneNames.get(id) + " (#" + id + ")").toArray(String[]::new);
            new MaterialAlertDialogBuilder(this).setTitle("Selecionar cena")
                    .setItems(labels, (dialog, position) ->
                            changeLiteral(block, index, menu, Integer.toString(ids.get(position)))).show();
            return;
        }
        if (kind == Game3DBlockCatalog.ArgumentKind.OBJECT_ID) {
            var def = definition(block);
            if (Game3DBlockCatalog.isRetired(def.op())) {
                toast("Bloco legado. Remova-o e componha a lógica com os blocos atuais.");
                return;
            }
            String shape = Game3DBlockCatalog.requiredObjectShape(def.op(), index);
            boolean cameraTarget = "set_camera_target".equals(def.op()) && index == 1;
            List<Integer> ids = objectNames.keySet().stream()
                    .filter(id -> acceptsObject(def.op(), index, id)).toList();
            if (ids.isEmpty()) {
                toast(switch (shape == null ? "" : shape) {
                    case "hud_joystick" -> "Adicione um Joystick à cena primeiro.";
                    case "hud_button" -> "Adicione um Botão à cena primeiro.";
                    case "hud_text" -> "Adicione um Texto HUD à cena primeiro.";
                    case "hud_bar" -> "Adicione uma Barra HUD à cena primeiro.";
                    case "character" -> "Adicione um Personagem à cena primeiro.";
                    case "camera" -> "Adicione uma Câmera à cena primeiro.";
                    default -> cameraTarget ? "Adicione um objeto 3D à cena para usar como alvo."
                            : "Adicione um objeto à cena primeiro.";
                });
                return;
            }
            String[] labels = ids.stream().map(id -> objectNames.get(id) + " (#" + id + ")").toArray(String[]::new);
            new MaterialAlertDialogBuilder(this).setTitle(objectSelectionLabel(def.op(), index))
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
                            markCheckpointDirty();
                        }
                    }).show();
            return;
        }
        EditText input = new EditText(this);
        boolean variable = kind == Game3DBlockCatalog.ArgumentKind.VARIABLE_NAME;
        boolean hudText = kind == Game3DBlockCatalog.ArgumentKind.HUD_TEXT_LITERAL;
        if (hudText) input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        input.setInputType(variable || hudText ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS :
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setSingleLine(true);
        input.setText(literal(menu));
        input.selectAll();
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(dp(24), 0, dp(24), 0);
        holder.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle(hudText ? "Texto HUD" : variable ? "Nome da variável" : "Valor numérico")
                .setView(holder).setNegativeButton("Cancelar", null).setPositiveButton("Aplicar", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString();
            if (!hudText) value = value.trim();
            if (!variable && !hudText) value = value.replace(',', '.');
            if (!kind.acceptsNativeLiteral(value)) {
                input.setError(hudText ? "Use até 80 caracteres em uma linha." : "Valor inválido.");
                return;
            }
            changeLiteral(block, index, menu, value);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void chooseAnimationClip(BlockView block, int index, BlockMenuItem menu) {
        if (readingClips || dragging || !(argumentView(block, 0) instanceof BlockMenuItem target)) return;
        String id = literal(target);
        if (!Game3DBlockCatalog.ArgumentKind.OBJECT_ID.acceptsNativeLiteral(id)) {
            toast("Selecione o Personagem no bloco primeiro.");
            return;
        }
        String hash = characterAssets.get(Integer.parseInt(id));
        String project = getIntent().getStringExtra(EXTRA_DRAFT_PROJECT);
        if (hash == null || project == null || !project.matches("[0-9]{1,18}")) {
            toast("Importe um GLB animado na Aparência do Personagem.");
            return;
        }
        java.nio.file.Path directory = java.nio.file.Path.of(pro.sketchware.workspace.WorkspacePathManager.b(project));
        readingClips = true;
        CLIP_READS.execute(() -> {
            String[] choices;
            try {
                choices = new Game3DCharacterAssets(directory).load(hash).clips().toArray(String[]::new);
            } catch (java.io.IOException | RuntimeException invalid) {
                choices = new String[0];
            }
            String[] available = choices;
            runOnUiThread(() -> {
                readingClips = false;
                if (isFinishing() || isDestroyed() || dragging || block.getParent() != pane || !id.equals(literal(target))) return;
                if (available.length == 0) {
                    toast("Nenhum clipe disponível para este Personagem.");
                    return;
                }
                new MaterialAlertDialogBuilder(this).setTitle("Clipe do bloco")
                        .setItems(available, (dialog, item) -> {
                            if (block.getParent() == pane && id.equals(literal(target))) {
                                changeLiteral(block, index, menu, available[item]);
                            }
                        }).show();
            });
        });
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
        return acceptsObject(op, 0, id);
    }

    private boolean acceptsObject(String op, int index, int id) {
        return objectNames.containsKey(id) && Game3DBlockCatalog.acceptsObjectShape(op, index, objectShapes.get(id));
    }

    private String objectSelectionLabel(String op, int index) {
        if ("set_camera_target".equals(op) && index == 1) return "Selecionar alvo 3D";
        String requiredShape = Game3DBlockCatalog.requiredObjectShape(op, index);
        return switch (requiredShape == null ? "" : requiredShape) {
            case "hud_joystick" -> "Selecionar joystick";
            case "hud_button" -> "Selecionar botão";
            case "hud_text" -> "Selecionar Texto HUD";
            case "hud_bar" -> "Selecionar Barra HUD";
            case "character" -> "Selecionar personagem";
            case "camera" -> "Selecionar câmera";
            default -> getString(R.string.game_3d_block_select_object);
        };
    }

    private void setLiteral(BlockView block, int index, BlockMenuItem menu, String value) {
        var def = definition(block);
        String display = value;
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.SCENE_ID) {
            display = Game3DBlockCatalog.ArgumentKind.SCENE_ID.acceptsNativeLiteral(value)
                    ? sceneNames.getOrDefault(Integer.parseInt(value), "Cena indisponível") : "Selecionar cena";
        }
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.OBJECT_ID) {
            if (Game3DBlockCatalog.ArgumentKind.OBJECT_ID.acceptsNativeLiteral(value)) {
                int id = Integer.parseInt(value);
                display = acceptsObject(def.op(), index, id) ? objectNames.get(id) : "Objeto indisponível";
            } else display = objectSelectionLabel(def.op(), index);
        }
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.CODE_SOURCE) {
            display = value.isBlank() ? "Editar código" : "Código definido";
        }
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.HUD_TEXT_LITERAL) {
            int length = value.codePointCount(0, value.length());
            display = value.isEmpty() ? "Vazio" : length <= 16 ? value
                    : value.substring(0, value.offsetByCodePoints(0, 16)) + "…";
        }
        if (def != null && index < def.arity() && def.arguments().get(index) == Game3DBlockCatalog.ArgumentKind.CLIP_NAME && value.isEmpty()) {
            display = "Nome do clipe";
        }
        menu.setArgValue(display);
        // BlockMenuItem normally reads back its displayed label. Serialization below reads this typed value.
        menu.U = value;
    }

    private void changeLiteral(BlockView block, int index, BlockMenuItem menu, String value) {
        if (index == 0 && definition(block) != null && "play_character_animation".equals(definition(block).op()) && !value.equals(literal(menu))
                && argumentView(block, 1) instanceof BlockMenuItem clip) setLiteral(block, 1, clip, "");
        setLiteral(block, index, menu, value);
        block.o();
        relayout();
        markCheckpointDirty();
    }

    private void clampLooseRoot(BlockView block) {
        if (block.E == null) {
            block.setX(Math.max(0, Math.min(dp(Game3DFloatingBlocksCodec.MAX_DP), block.getX())));
            block.setY(Math.max(0, Math.min(dp(Game3DFloatingBlocksCodec.MAX_DP), block.getY())));
        }
    }

    private void relayout() {
        for (int i = 0; i < pane.getChildCount(); i++) {
            if (pane.getChildAt(i) instanceof BlockView block && block.E == null) block.k();
        }
        pane.b();
        pane.requestLayout();
    }

    private Game3DBlockAstCodec.Workspace snapshot() {
        Map<String, Integer> roots = new LinkedHashMap<>(otherRoots);
        if (pane.getRoot().ha != NONE) roots.put(event.id(), pane.getRoot().ha);
        List<Game3DBlockAstCodec.NativeBlock> all = new ArrayList<>(otherBlocks);
        BlockView first = pane.a(pane.getRoot().ha);
        if (first != null) for (BlockView block : first.getAllChildren()) {
            all.add(snapshotBlock(block));
        }
        return new Game3DBlockAstCodec.Workspace(roots, all);
    }

    private Game3DBlockAstCodec.NativeBlock snapshotBlock(BlockView block) {
        BlockBean bean = block.getBean();
        List<String> values = new ArrayList<>();
        for (View child : block.V) {
            if (child instanceof BlockMenuItem menu) values.add(literal(menu));
            else if (child instanceof BlockView reporter) values.add("@" + reporter.getTag());
        }
        return new Game3DBlockAstCodec.NativeBlock(bean.id, bean.opCode, bean.spec, bean.type,
                definition(block).color(), values, bean.nextBlock, bean.subStack1, bean.subStack2);
    }

    private void finishWithWorkspace(JsonObject program) {
        String serialized = program.toString();
        if (serialized.length() > MAX_TRANSFER) {
            throw new IllegalArgumentException("Área de blocos grande demais.");
        }
        closingWorkspace = true;
        ui.removeCallbacks(checkpointDebounce);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        checkpointAsync(generation -> {
            var result = new Intent().putExtra(EXTRA_PROGRAM, serialized);
            if (generation != null) result.putExtra(EXTRA_DRAFT_GENERATION, generation);
            setResult(RESULT_OK, result);
            finish();
        });
    }

    private JsonObject validatedProgram() {
        var workspace = snapshot();
        for (var block : workspace.blocks()) {
            var def = Game3DBlockCatalog.find("ifElse".equals(block.opCode()) ? "if" : block.opCode());
            for (int i = 0; i < def.arity(); i++) {
                var kind = def.arguments().get(i);
                String value = block.parameters().get(i);
                if (kind == Game3DBlockCatalog.ArgumentKind.SCENE_ID
                        && (!kind.acceptsNativeLiteral(value) || !sceneNames.containsKey(Integer.parseInt(value)))) {
                    throw new IllegalArgumentException("Selecione outra cena deste projeto.");
                }
                if (kind == Game3DBlockCatalog.ArgumentKind.OBJECT_ID
                        && (!kind.acceptsNativeLiteral(value) || !acceptsObject(def.op(), i, Integer.parseInt(value)))) {
                    throw new IllegalArgumentException(objectSelectionLabel(def.op(), i) + " nesta cena.");
                }
            }
        }
        var encoded = Game3DBlockAstCodec.encode(workspace);
        // Validate the whole program (variables are shared), but an event editor
        // never rewrites unrelated events in the document.
        return Game3DBlockAstCodec.patchEvent(originalProgram, original, encoded, event.id());
    }

    private void saveProgram() {
        if (closingWorkspace) return;
        clearDrag(true);
        try {
            finishWithWorkspace(validatedProgram());
        } catch (RuntimeException invalid) {
            showInvalidDraft(invalid, false);
        }
    }

    private void requestClose() {
        if (closingWorkspace) return;
        if (dragging) { clearDrag(true); return; }
        if (paletteOpen) { setPaletteOpen(false, true); return; }
        try {
            var program = validatedProgram();
            if (program.equals(originalProgram)
                    && draftGeneration == null && checkpointRevision == 0) {
                finish();
            } else {
                finishWithWorkspace(program);
            }
        } catch (RuntimeException invalid) {
            showInvalidDraft(invalid, true);
        }
    }

    private void showInvalidDraft(RuntimeException error, boolean offerDiscard) {
        var dialog = new MaterialAlertDialogBuilder(this).setTitle("Revise os blocos")
                .setMessage(error.getMessage() == null ? "Confira os encaixes e os valores." : error.getMessage())
                .setPositiveButton("Continuar editando", null);
        if (offerDiscard) dialog.setNegativeButton("Descartar alterações", (ignored, which) -> discardDraft());
        dialog.show();
    }

    private void discardDraft() {
        if (closingWorkspace) return;
        closingWorkspace = true;
        ui.removeCallbacks(checkpointDebounce);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        if (!checkpointWritable) {
            finish();
            return;
        }
        CHECKPOINT_IO.submit(() -> {
            try {
                if (checkpointWritable && draftGeneration != null) {
                    draftStore.delete(draftScope, draftBase, draftGeneration);
                }
            } catch (RuntimeException | IOException conflict) {
                postCheckpointWarning("Não pude excluir esse rascunho com segurança. O arquivo foi preservado.");
            }
            ui.post(() -> { if (!isDestroyed()) finish(); });
        });
    }

    @Override public void onPause() {
        ui.removeCallbacks(checkpointDebounce);
        if (pane != null && !closingWorkspace && checkpointWritable) {
            clearDrag(true);
            Future<?> pending = checkpointAsync(null);
            if (pending != null) {
                try {
                    pending.get(CHECKPOINT_PAUSE_WAIT_MS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                } catch (TimeoutException | ExecutionException deferred) {
                    // A slow flush keeps running on the worker without blocking the Android lifecycle.
                }
            }
        }
        super.onPause();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle state) {
        if (pane != null) {
            clearDrag(true);
            state.putString(DRAFT, GSON.toJson(snapshot()));
            state.putBoolean("draft_pending", checkpointRevision > checkedRevision);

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
