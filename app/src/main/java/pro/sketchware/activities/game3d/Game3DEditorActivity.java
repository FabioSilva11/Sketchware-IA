package pro.sketchware.activities.game3d;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.KeyEvent;
import android.view.View;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.godotengine.godot.Godot;
import org.godotengine.godot.GodotActivity;
import org.godotengine.godot.plugin.GodotPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;

import mod.hey.studios.activity.managers.assets.ManageAssetsActivity;
import pro.sketchware.R;
import pro.sketchware.databinding.DesignDrawerItemBinding;
import pro.sketchware.workspace.RecentProjectsRegistry;
import pro.sketchware.workspace.WorkspacePathManager;

public final class Game3DEditorActivity extends GodotActivity {
    private static final String STATE_EXPORT_PICKER = "game3d_export_picker";
    private static final String STATE_EXPORT_STAGE = "game3d_export_stage";
    private static final String STATE_ACTIVE_SCENE = "game3d_active_scene";
    private static final String STATE_BLOCK_SCENE = "game3d_block_scene";
    private static final ExecutorService EXPORT_IO = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean EXPORT_WRITING = new AtomicBoolean();

    private String scenePath;
    private Path exportScenePath;
    private Path savedSingleSource;
    private Path collectionPath;
    private final Game3DSceneCollection scenes = new Game3DSceneCollection();
    private JsonObject savedCollection;
    private int activeSceneId;
    private int pendingBlockSceneId;
    private Game3DViewportBridge viewportBridge;
    private Game3DNativeEditorController editor;
    private final Game3DNativeDocument document = new Game3DNativeDocument();
    private boolean readOnly;
    private String projectName = "";
    private String projectId;
    private boolean exportPickerPending;
    private boolean hasSavedCollection;
    private String preparedExportName;
    private final ActivityResultLauncher<String> createExportDocument = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip") {
                @NonNull
                @Override
                public Intent createIntent(@NonNull Context context, @NonNull String input) {
                    return super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                }
            }, this::onExportDestination);

    private static final int MAX_NATIVE_BLOCK_TRANSFER = 180_000;
    private final ActivityResultLauncher<Intent> editBlocks = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                int requestedScene = pendingBlockSceneId;
                pendingBlockSceneId = 0;
                if (readOnly || editor == null || result.getResultCode() != RESULT_OK || result.getData() == null) return;
                if (requestedScene == 0 || activeSceneId != requestedScene) {
                    Toast.makeText(this, R.string.game_3d_scene_blocks_mismatch, Toast.LENGTH_LONG).show();
                    return;
                }
                String raw = result.getData().getStringExtra("program");
                try {
                    if (raw == null || raw.length() > MAX_NATIVE_BLOCK_TRANSFER) throw new IllegalArgumentException();
                    JsonElement value = JsonParser.parseString(raw);
                    if (!value.isJsonObject() || !document.setProgram(value.getAsJsonObject())) throw new IllegalArgumentException();
                    editor.blockProgramChanged();
                } catch (RuntimeException invalid) {
                    Toast.makeText(this, "Blocos inválidos. A cena não foi alterada.", Toast.LENGTH_LONG).show();
                }
            });

    void openBlocks(String event) {
        if (readOnly || editor == null || !Set.of("start", "update").contains(event)
                || !editor.beforeOpeningBlocks() || pendingBlockSceneId != 0) return;
        if (hasSceneChanges()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_scene_save_before_blocks)
                    .setMessage(R.string.game_3d_scene_save_before_blocks_body)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.game_3d_scene_save_and_open, (dialog, which) -> {
                        if (editor.save()) launchBlocks(event);
                    })
                    .show();
        } else launchBlocks(event);
    }

    private void launchBlocks(String event) {
        JsonArray objects = new JsonArray();
        for (JsonObject object : document.objects()) {
            JsonObject summary = new JsonObject();
            summary.add("id", object.get("id"));
            summary.add("name", object.get("name"));
            objects.add(summary);
        }
        String program = document.getProgram().toString();
        String sceneObjects = objects.toString();
        if (program.length() + sceneObjects.length() > MAX_NATIVE_BLOCK_TRANSFER) {
            Toast.makeText(this, "Muitos blocos para abrir no editor.", Toast.LENGTH_LONG).show();
            return;
        }
        pendingBlockSceneId = activeSceneId;
        try {
            editBlocks.launch(new Intent(this, Game3DNativeBlocksActivity.class)
                    .putExtra("program", program).putExtra("objects", sceneObjects).putExtra("event", event));
        } catch (android.content.ActivityNotFoundException unavailable) {
            pendingBlockSceneId = 0;
            sceneOperationFailed();
        }
    }

    String currentSceneTitle() {
        for (var scene : scenes.listScenes()) if (scene.id() == activeSceneId) return scene.name();
        return getString(R.string.game_3d_scene_current);
    }

    private void openProjectScenes(@Nullable Bundle state, Path legacyPath) {
        exportScenePath = legacyPath.resolveSibling("scenegraph-v4.json");
        collectionPath = legacyPath.resolveSibling("scene-collection-v1.json");
        if (Files.exists(collectionPath, LinkOption.NOFOLLOW_LINKS)) {
            readOnly = !scenes.open(collectionPath);
            hasSavedCollection = !readOnly;
        } else {
            if (Files.exists(exportScenePath, LinkOption.NOFOLLOW_LINKS)) {
                readOnly = !document.open(exportScenePath);
                if (!readOnly) savedSingleSource = exportScenePath;
            } else if (Files.exists(legacyPath, LinkOption.NOFOLLOW_LINKS)) {
                readOnly = !document.openLegacy(legacyPath);
                if (!readOnly) savedSingleSource = legacyPath;
            }
            // Import the existing project in memory only; don't overwrite its old scene file.
            if (!readOnly && !scenes.fromSingle(projectName, document)) {
                readOnly = !scenes.fromSingle(getString(R.string.game_3d_scene_default), document);
            }
        }
        if (readOnly) return;
        int restored = state == null ? 0 : state.getInt(STATE_ACTIVE_SCENE, 0);
        activeSceneId = scenes.readScene(restored) != null ? restored : scenes.initialId();
        JsonObject first = scenes.readScene(activeSceneId);
        readOnly = first == null || !document.load(first);
        if (!readOnly) savedCollection = scenes.snapshot();
    }

    boolean hasSceneChanges() {
        return !readOnly && (savedCollection == null || !savedCollection.equals(scenes.snapshot())
                || !document.snapshot().equals(scenes.readScene(activeSceneId)));
    }

    boolean saveScenes() {
        if (!captureActiveScene() || collectionPath == null || !scenes.save(collectionPath)) return false;
        savedCollection = scenes.snapshot();
        hasSavedCollection = true;
        return true;
    }

    private boolean captureActiveScene() {
        return !readOnly && scenes.replaceScene(activeSceneId, document.snapshot());
    }

    private boolean loadScene(int id, boolean capture) {
        if (id == activeSceneId) return true;
        JsonObject target = scenes.readScene(id);
        if (target == null || (capture && !captureActiveScene()) || !document.load(target)) return false;
        activeSceneId = id;
        editor.sceneChanged();
        return true;
    }

    void openScenePicker() {
        if (readOnly || editor == null || !editor.beforeSwitchingScenes()) return;
        var items = scenes.listScenes();
        String[] labels = sceneLabels(items);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.game_3d_scenes_title)
                .setItems(labels, (dialog, which) -> {
                    if (!loadScene(items.get(which).id(), true)) sceneOperationFailed();
                })
                .setPositiveButton(R.string.game_3d_scene_new, (dialog, which) -> requestSceneName(
                        R.string.game_3d_scene_new, "", name -> {
                            if (!captureActiveScene()) { sceneOperationFailed(); return; }
                            int id = scenes.create(name);
                            if (id == 0 || !loadScene(id, false)) sceneOperationFailed();
                        }))
                .setNeutralButton(R.string.game_3d_scene_manage, (dialog, which) -> manageScenes())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private String[] sceneLabels(List<Game3DSceneCollection.SceneSummary> items) {
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            String name = item.name();
            if (item.id() == scenes.initialId()) name = getString(R.string.game_3d_scene_initial_label, name);
            if (item.id() == activeSceneId) name = getString(R.string.game_3d_scene_active_label, name);
            labels[i] = name;
        }
        return labels;
    }

    private void manageScenes() {
        var items = scenes.listScenes();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.game_3d_scene_manage)
                .setItems(sceneLabels(items), (dialog, which) -> showSceneActions(items.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showSceneActions(Game3DSceneCollection.SceneSummary item) {
        List<CharSequence> titles = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        titles.add(getString(R.string.game_3d_scene_rename));
        actions.add(() -> requestSceneName(R.string.game_3d_scene_rename, item.name(), name -> {
            if (!scenes.rename(item.id(), name)) sceneOperationFailed();
            else editor.refreshSceneLabel();
        }));
        titles.add(getString(R.string.game_3d_scene_duplicate));
        actions.add(() -> requestSceneName(R.string.game_3d_scene_duplicate, "", name -> {
            if (!captureActiveScene()) { sceneOperationFailed(); return; }
            int duplicate = scenes.duplicate(item.id(), name);
            if (duplicate == 0 || !loadScene(duplicate, false)) sceneOperationFailed();
        }));
        if (item.id() != scenes.initialId()) {
            titles.add(getString(R.string.game_3d_scene_set_initial));
            actions.add(() -> {
                if (!scenes.makeInitial(item.id())) sceneOperationFailed();
                else editor.refreshSceneLabel();
            });
        }
        if (scenes.listScenes().size() > 1) {
            titles.add(getString(R.string.game_3d_scene_delete));
            actions.add(() -> new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_scene_delete)
                    .setMessage(getString(R.string.game_3d_scene_delete_body, item.name()))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.game_3d_scene_delete, (dialog, which) -> {
                        if (!scenes.deleteScene(item.id())) sceneOperationFailed();
                        else if (item.id() == activeSceneId) {
                            if (!loadScene(scenes.initialId(), false)) sceneOperationFailed();
                        } else editor.refreshSceneLabel();
                    })
                    .show());
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(item.name())
                .setItems(titles.toArray(new CharSequence[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void requestSceneName(int title, String current, Consumer<String> onAccept) {
        EditText input = new androidx.appcompat.widget.AppCompatEditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        // The canonical limit is 64 Unicode code points; a supplementary character uses two UTF-16 units.
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(128)});
        input.setHint(R.string.game_3d_scene_name);
        input.setText(current);
        input.setSelectAllOnFocus(true);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        var wrapper = new LinearLayout(this);
        wrapper.setPadding(padding, 0, padding, 0);
        wrapper.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setView(wrapper)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> onAccept.accept(input.getText().toString()))
                .show();
    }

    private void sceneOperationFailed() {
        Toast.makeText(this, R.string.game_3d_scene_change_failed, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onCreate(@Nullable Bundle state) {
        exportPickerPending = state != null && state.getBoolean(STATE_EXPORT_PICKER);
        preparedExportName = state == null ? null : state.getString(STATE_EXPORT_STAGE);
        pendingBlockSceneId = state == null ? 0 : state.getInt(STATE_BLOCK_SCENE, 0);
        projectId = getIntent().getStringExtra("sc_id");
        if (projectId != null && projectId.matches("[0-9]{1,18}")) {
            File directory = new File(WorkspacePathManager.b(projectId));
            if (new File(WorkspacePathManager.c(projectId), "project").isFile()
                    && (directory.isDirectory() || directory.mkdirs())) {
                scenePath = new File(directory, "scene3d.json").getAbsolutePath();
                var metadata = RecentProjectsRegistry.b(projectId);
                if (metadata != null && metadata.get("my_ws_name") instanceof String name
                        && name.length() <= 128) {
                    projectName = name;
                }
            }
        }
        super.onCreate(state);
        if (scenePath == null) {
            Toast.makeText(this, R.string.game_3d_open_failed, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        openProjectScenes(state, new File(scenePath).toPath());
        if (readOnly) {
            // Do not display the starter objects as if the damaged project contained them.
            var emptyDisplay = document.snapshot();
            emptyDisplay.add("objects", new JsonArray());
            document.load(emptyDisplay);
        }
        MaterialToolbar toolbar = findViewById(R.id.game_3d_toolbar);
        toolbar.inflateMenu(R.menu.design_view_menu);
        toolbar.inflateMenu(R.menu.game_design_menu);
        if (viewportBridge != null) {
            editor = new Game3DNativeEditorController(this, document, collectionPath, viewportBridge, readOnly);
            editor.mount();
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { requestEditorClose(); }
        });
        configureProjectFilesDrawer(projectId);
        if (readOnly) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_open_invalid_title)
                    .setMessage(R.string.game_3d_open_invalid_preserved)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    @NonNull
    @Override
    public Set<GodotPlugin> getHostPlugins(@NonNull Godot godot) {
        if (viewportBridge == null) viewportBridge = new Game3DViewportBridge(godot);
        Set<GodotPlugin> plugins = new HashSet<>(super.getHostPlugins(godot));
        plugins.add(viewportBridge);
        return plugins;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // A focused GodotSurfaceView otherwise handles KEYCODE_BACK as game input
        // and can terminate its process before Android reaches the editor dispatcher.
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()
                    && event.getRepeatCount() == 0) {
                getOnBackPressedDispatcher().onBackPressed();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void requestEditorClose() {
        if (editor != null && editor.handleBack()) return;
        if (editor != null && editor.hasUnsavedChanges()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_exit_title)
                    .setMessage(R.string.game_3d_exit_message)
                    .setNegativeButton(R.string.common_word_cancel, null)
                    .setPositiveButton(R.string.game_3d_exit_discard, (dialog, which) -> finish())
                    .show();
        } else {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (editor != null) editor.detach();
        super.onDestroy();
    }

    private void configureProjectFilesDrawer(String projectId) {
        DrawerLayout drawer = findViewById(R.id.game_3d_drawer);
        MaterialToolbar toolbar = findViewById(R.id.game_3d_toolbar);
        LinearLayout drawerItems = findViewById(R.id.game_3d_files_items);
        if (!projectName.isBlank()) toolbar.setTitle(projectName);
        toolbar.setSubtitle(projectId);

        // Like the 2D editor, open the drawer from the toolbar rather than stealing stage gestures.
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END);
        toolbar.setNavigationOnClickListener(v -> {
            if (drawer.isDrawerVisible(GravityCompat.END)) {
                drawer.closeDrawer(GravityCompat.END);
            } else {
                requestEditorClose();
            }
        });
        var drawerButton = toolbar.getMenu().findItem(R.id.design_actionbar_titleopen_drawer);
        if (drawerButton != null) drawerButton.setTitle(R.string.game_3d_project_files_title);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.design_actionbar_titleopen_drawer) {
                drawer.openDrawer(GravityCompat.END);
                return true;
            }
            return editor != null && editor.handleToolbarAction(item.getItemId());
        });

        OnBackPressedCallback closeDrawerOnBack = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                drawer.closeDrawer(GravityCompat.END);
            }
        };
        getOnBackPressedDispatcher().addCallback(this, closeDrawerOnBack);
        drawer.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerSlide(@NonNull View drawerView, float slideOffset) {
                closeDrawerOnBack.setEnabled(slideOffset > 0f);
            }
        });
        closeDrawerOnBack.setEnabled(drawer.isDrawerVisible(GravityCompat.END));

        DesignDrawerItemBinding assets = DesignDrawerItemBinding.inflate(getLayoutInflater(), drawerItems, false);
        assets.getRoot().setStrokeWidth(0);
        assets.imgIcon.setImageResource(R.drawable.ic_mtrl_file_present);
        assets.tvRootTitle.setText(R.string.game_3d_assets_title);
        assets.tvSubTitle.setText(R.string.game_3d_assets_description);
        assets.getRoot().setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.END);
            Intent intent = new Intent(this, ManageAssetsActivity.class);
            intent.putExtra("sc_id", projectId);
            startActivity(intent);
        });
        drawerItems.addView(assets.getRoot());

        DesignDrawerItemBinding export = DesignDrawerItemBinding.inflate(getLayoutInflater(), drawerItems, false);
        export.getRoot().setStrokeWidth(0);
        export.imgIcon.setImageResource(R.drawable.ic_mtrl_export);
        export.tvRootTitle.setText(R.string.game_3d_export_godot_title);
        export.tvSubTitle.setText(R.string.game_3d_export_godot_description);
        export.getRoot().setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.END);
            chooseExportDestination(projectId);
        });
        drawerItems.addView(export.getRoot());
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putBoolean(STATE_EXPORT_PICKER, exportPickerPending);
        state.putString(STATE_EXPORT_STAGE, preparedExportName);
        state.putInt(STATE_ACTIVE_SCENE, activeSceneId);
        state.putInt(STATE_BLOCK_SCENE, pendingBlockSceneId);
        super.onSaveInstanceState(state);
    }

    private void chooseExportDestination(String projectId) {
        if (exportPickerPending || EXPORT_WRITING.get()) {
            Toast.makeText(this, R.string.game_3d_export_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean collection = hasSavedCollection;
        final Path source = collection ? collectionPath : savedSingleSource;
        if (readOnly || (editor != null && editor.hasUnsavedChanges())
                || source == null || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            Toast.makeText(this, R.string.game_3d_export_save_first, Toast.LENGTH_LONG).show();
            return;
        }
        if (!EXPORT_WRITING.compareAndSet(false, true)) {
            Toast.makeText(this, R.string.game_3d_export_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        // Build one validated, immutable private ZIP before offering a destination. No subsequent
        // editor selection or save can change the bytes associated with this picker request.
        Context context = getApplicationContext();
        EXPORT_IO.execute(() -> prepareExport(context, projectId, source, collection));
    }

    private void prepareExport(Context context, String projectId, Path savedSource, boolean collection) {
        File zip = null;
        int failure = R.string.game_3d_export_failed;
        boolean built = false;
        try {
            String token = UUID.randomUUID().toString().replace("-", "");
            zip = Files.createFile(context.getCacheDir().toPath()
                    .resolve("game3d-prepared-" + token + ".zip")).toFile();
            if (collection) {
                GodotSceneCollectionArchive.write(zip.toPath(), savedSource, context.getAssets()::open);
            } else {
                GodotProjectArchive.write(zip.toPath(), savedSource, context.getAssets()::open);
            }
            built = true;
        } catch (GodotSceneCollectionArchive.UnsupportedModelException unsupported) {
            failure = R.string.game_3d_export_glb_unavailable;
        } catch (GodotProjectArchive.MissingSceneException missing) {
            failure = R.string.game_3d_export_save_first;
        } catch (GodotProjectArchive.InvalidSceneException invalid) {
            failure = R.string.game_3d_export_invalid_scene;
        } catch (IOException | RuntimeException ignored) {
            // No external destination has been created yet.
        } finally {
            if (!built && zip != null) zip.delete();
        }
        File prepared = built ? zip : null;
        int error = failure;
        runOnUiThread(() -> {
            EXPORT_WRITING.set(false);
            if (isFinishing() || isDestroyed()) {
                if (prepared != null) prepared.delete();
            } else if (prepared != null) {
                launchExportPicker(projectId, prepared);
            } else {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void launchExportPicker(String projectId, File prepared) {
        preparedExportName = prepared.getName();
        exportPickerPending = true;
        try {
            createExportDocument.launch("sketchware-3d-" + projectId + ".zip");
        } catch (RuntimeException unavailable) {
            exportPickerPending = false;
            preparedExportName = null;
            prepared.delete();
            Toast.makeText(this, R.string.game_3d_export_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void onExportDestination(@Nullable Uri uri) {
        String candidate = preparedExportName;
        boolean expected = exportPickerPending;
        exportPickerPending = false;
        preparedExportName = null;
        if (!expected) return;
        Context context = getApplicationContext();
        ContentResolver resolver = context.getContentResolver();
        // A basename is sufficient to restore a picker after recreation; do not accept an
        // arbitrary path or an app-external replacement for a prepared ZIP.
        File prepared = candidate != null && candidate.matches("game3d-prepared-[0-9a-f]{32}\\.zip")
                ? new File(context.getCacheDir(), candidate) : null;
        if (uri == null) {
            if (prepared != null) prepared.delete();
            return;
        }
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || !DocumentsContract.isDocumentUri(context, uri)) {
            if (prepared != null) prepared.delete();
            Toast.makeText(this, R.string.game_3d_export_failed, Toast.LENGTH_LONG).show();
            return;
        }
        if (!EXPORT_WRITING.compareAndSet(false, true)) {
            if (prepared != null) prepared.delete();
            EXPORT_IO.execute(() -> discardExport(resolver, uri));
            Toast.makeText(this, R.string.game_3d_export_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        EXPORT_IO.execute(() -> {
            int message = R.string.game_3d_export_failed;
            try {
                if (prepared == null || !Files.isRegularFile(prepared.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Prepared export is unavailable");
                }
                try (InputStream input = Files.newInputStream(prepared.toPath(), LinkOption.NOFOLLOW_LINKS);
                     OutputStream output = resolver.openOutputStream(uri, "wt")) {
                    if (output == null) throw new IOException("Unable to open export document");
                    byte[] buffer = new byte[8192];
                    for (int count; (count = input.read(buffer)) != -1; ) output.write(buffer, 0, count);
                }
                message = R.string.game_3d_export_complete;
            } catch (IOException | RuntimeException ignored) {
                // ACTION_CREATE_DOCUMENT created this file for this request; remove partial output.
            } finally {
                if (prepared != null) prepared.delete();
                if (message != R.string.game_3d_export_complete) discardExport(resolver, uri);
                EXPORT_WRITING.set(false);
            }
            int result = message;
            runOnUiThread(() -> Toast.makeText(context, result, Toast.LENGTH_LONG).show());
        });
    }

    private static void discardExport(ContentResolver resolver, Uri uri) {
        try {
            // ACTION_CREATE_DOCUMENT returns a newly created file, not an existing document.
            DocumentsContract.deleteDocument(resolver, uri);
        } catch (IOException | RuntimeException ignored) {
            // Not all local providers implement or permit document deletion.
        }
    }

    @Override
    protected int getGodotAppLayout() {
        return R.layout.activity_game_3d_native_editor;
    }

    @Override
    public List<String> getCommandLine() {
        var arguments = new ArrayList<>(super.getCommandLine());
        if (scenePath != null) {
            arguments.add("--rendering-method");
            arguments.add("gl_compatibility");
            arguments.add("--");
            arguments.add("scene_file=" + scenePath);
            if (!projectName.isBlank()) arguments.add("project_name=" + projectName);
            arguments.add("project_id=" + projectId);
        }
        return arguments;
    }
}
