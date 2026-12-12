package pro.sketchware.activities.game3d;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
    private static final String STATE_BLOCK_BASE = "game3d_block_base";
    private static final String STATE_BLOCK_EVENT = "game3d_block_event";
    private static final String STATE_BLOCK_SCENE = "game3d_block_scene";
    private static final String STATE_MODEL_SCENE = "game3d_model_scene";
    private static final String STATE_CHARACTER_SCENE = "game3d_character_scene";
    private static final String STATE_CHARACTER_ID = "game3d_character_id";
    private static final String STATE_CHARACTER_APPEARANCE = "game3d_character_appearance";
    private static final String STATE_IMAGE_SCENE = "game3d_image_scene";
    private static final String STATE_IMAGE_X = "game3d_image_x";
    private static final String STATE_IMAGE_Y = "game3d_image_y";
    private static final ExecutorService HUD_IMAGE_IO = Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.ThreadPoolExecutor CHARACTER_IO =
            new java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(2),
                    task -> new Thread(task, "sketchware-character-glb"));
    static { CHARACTER_IO.allowCoreThreadTimeOut(true); }
    private static final ExecutorService EXPORT_IO = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean EXPORT_WRITING = new AtomicBoolean();
    private static final long AUTOSAVE_DELAY_MS = 650;

    private String scenePath;
    private Path exportScenePath;
    private Path savedSingleSource;
    private Path collectionPath;
    private GameSourceProject3d scenes;
    private View legacySourceCard;
    private JsonObject savedCollection;
    private final Handler autosaveHandler = new Handler(Looper.getMainLooper());
    private final Game3DAutosaveQueue autosave = new Game3DAutosaveQueue(new Game3DAutosaveQueue.Timer() {
        @Override public void post(Runnable task) { autosaveHandler.postDelayed(task, AUTOSAVE_DELAY_MS); }
        @Override public void cancel(Runnable task) { autosaveHandler.removeCallbacks(task); }
    }, this::hasSceneChanges, this::saveScenes, this::showAutosaveFailure);
    private boolean warnedAutosaveFailure;
    private boolean discardUnsavedOnExit;
    private int activeSceneId;
    private int pendingBlockSceneId;
    private String pendingBlockEvent;
    private String pendingBlockBase;
    // Only cleared after the exact authoring generation has been durably saved into the project.
    private BlockDraftReceipt acceptedBlockDraft;
    private record BlockDraftReceipt(Game3DBlockDraftStore.Scope scope, String base, String generation) {}
    private boolean unsavedFloatingBlocks;
    private Game3DViewportBridge viewportBridge;
    private Game3DModelAssets modelAssets;
    private Game3DModelPicker modelPicker;
    private Game3DCharacterAssets characterModelStore;
    private record CharacterTarget(int scene, int id, String appearance) {}
    private CharacterTarget pendingCharacterTarget;
    private boolean readingCharacterModel;
    private final ActivityResultLauncher<String[]> pickCharacterDocument = registerForActivityResult(
            Game3DModelPicker.openDocument(), this::onPickedCharacterModel);
    private Game3DHudImageAssets hudImageStore;
    private int pendingImageScene, pendingImageX = -1, pendingImageY = -1;
    private boolean importingHudImage;
    private final ActivityResultLauncher<String[]> pickImageDocument = registerForActivityResult(
            new ActivityResultContracts.OpenDocument() {
                @NonNull @Override
                public Intent createIntent(@NonNull Context context, @NonNull String[] input) {
                    return super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                }
            }, this::onPickedHudImage);
    private record SurfaceTextureTarget(int sceneId, int id, String sceneVisit, long revision, String previous) {}
    private SurfaceTextureTarget pendingSurfaceTexture;
    private final ActivityResultLauncher<String[]> pickSurfaceTextureDocument = registerForActivityResult(
            new ActivityResultContracts.OpenDocument() {
                @NonNull @Override
                public Intent createIntent(@NonNull Context context, @NonNull String[] input) {
                    return super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                }
            }, this::onPickedSurfaceTexture);
    private int pendingModelScene;
    private boolean importingModel;
    private boolean readingModels;
    private final ActivityResultLauncher<String[]> pickModel = registerForActivityResult(
            Game3DModelPicker.openDocument(), this::onPickedModel);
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

    private String pendingBlockTransfer;
    private final ActivityResultLauncher<Intent> editBlocks = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                int requestedScene = pendingBlockSceneId;
                String requestedEvent = pendingBlockEvent;
                String requestedBase = pendingBlockBase;
                pendingBlockSceneId = 0;
                pendingBlockEvent = null;
                pendingBlockBase = null;
                String transfer = pendingBlockTransfer;
                pendingBlockTransfer = null;
                if (readOnly || editor == null || scenes == null
                        || result.getResultCode() != RESULT_OK || result.getData() == null) {
                    Game3DBlockTransfer.clear(this, transfer);
                    return;
                }
                if (requestedScene == 0 || activeSceneId != requestedScene
                        || Game3DBlockCatalog.findEvent(requestedEvent) == null || transfer == null
                        || !transfer.equals(result.getData().getStringExtra(Game3DBlockTransfer.EXTRA))) {
                    Game3DBlockTransfer.clear(this, transfer);
                    Toast.makeText(this, R.string.game_3d_scene_blocks_mismatch, Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    if (requestedBase == null || !requestedBase.equals(blockBase(requestedEvent,
                            document.getProgram().toString(), blockObjects().toString()))) {
                        Toast.makeText(this, R.string.game_3d_scene_blocks_mismatch, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String raw = Game3DBlockTransfer.read(this, transfer, true);
                    var encoded = JsonParser.parseString(raw).getAsJsonObject();
                    var next = document.getProgram();
                    if (encoded.has(requestedEvent)) next.add(requestedEvent, encoded.get(requestedEvent));
                    else next.remove(requestedEvent);
                    if (!scenes.allowsSceneTargets(requestedScene, next)) {
                        Toast.makeText(this, R.string.game_3d_scene_invalid_transition, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String generation = result.getData().getStringExtra(Game3DNativeBlocksActivity.EXTRA_DRAFT_GENERATION);
                    BlockDraftReceipt receipt = null;
                    if (generation != null) {
                        // Accept only the identity supplied to this launch and a canonical UUID.
                        if (requestedBase == null || !java.util.UUID.fromString(generation).toString().equals(generation)) {
                            throw new IllegalArgumentException();
                        }
                        receipt = new BlockDraftReceipt(new Game3DBlockDraftStore.Scope(
                                projectId, requestedScene, requestedEvent), requestedBase, generation);
                    }
                    // Discard legacy islands for this event without modifying any other event.
                    if (!document.setProgramAndFloating(next, requestedEvent, new JsonArray())) {
                        throw new IllegalArgumentException();
                    }
                    acceptedBlockDraft = receipt;
                    editor.blockProgramChanged();
                    scheduleAutosave();
                } catch (RuntimeException invalid) {
                    Toast.makeText(this, "Blocos inválidos. A cena não foi alterada.", Toast.LENGTH_LONG).show();
                } finally {
                    Game3DBlockTransfer.clear(this, transfer);
                }
            });

    void requestImmersivePreview() {
        if (readOnly || editor == null || !editor.beforeSwitchingScenes()) return;
        if (flushForNavigation()) launchImmersivePreview();
    }

    private void launchImmersivePreview() {
        try {
            startActivity(Game3DPreviewActivity.createIntent(this, scenes.runtimeCollection(), activeSceneId, projectId));
        } catch (IllegalArgumentException invalid) {
            GameSourceDialog.showError(this, invalid.getMessage());
        } catch (IOException | RuntimeException error) {
            Toast.makeText(this, R.string.game_3d_playtest_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void pickGlbModel() {
        if (modelPicker == null || readOnly || editor == null || !editor.beforeOpeningBlocks()) return;
        if (pendingModelScene != 0 || importingModel || readingModels) {
            Toast.makeText(this, R.string.game_3d_model_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        pendingModelScene = activeSceneId;
        try {
            pickModel.launch(Game3DModelPicker.mimeTypes());
        } catch (RuntimeException unavailable) {
            pendingModelScene = 0;
            showImportError(getString(R.string.game_3d_model_picker_error));
        }
    }

    private void openModelLibrary() {
        if (modelPicker == null || readOnly || editor == null || !editor.beforeOpeningBlocks()) return;
        if (pendingModelScene != 0 || importingModel || readingModels) {
            Toast.makeText(this, R.string.game_3d_model_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        int scene = activeSceneId;
        readingModels = true;
        modelPicker.listModels(models -> {
            readingModels = false;
            if (!canUseModelLibrary(scene)) return;
            var dialog = new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_model_library_title)
                    .setNegativeButton(R.string.common_word_cancel, null)
                    .setNeutralButton(R.string.game_3d_model_import_title, (d, which) -> pickGlbModel());
            if (models.isEmpty()) {
                dialog.setMessage(R.string.game_3d_model_library_empty);
            } else {
                var counts = new java.util.HashMap<String, Integer>();
                for (var model : models) counts.merge(model.displayName().toLowerCase(java.util.Locale.ROOT), 1, Integer::sum);
                var labels = new CharSequence[models.size()];
                for (int i = 0; i < models.size(); i++) {
                    var model = models.get(i);
                    String label = model.displayName();
                    labels[i] = counts.get(label.toLowerCase(java.util.Locale.ROOT)) > 1
                            ? getString(R.string.game_3d_model_library_duplicate, label, model.id().substring(0, 8))
                            : label;
                }
                dialog.setItems(labels, (d, i) -> selectLibraryModel(scene, models.get(i).id()));
            }
            dialog.show();
        }, () -> modelLibraryError(scene, R.string.game_3d_model_library_error));
    }

    private void selectLibraryModel(int scene, String id) {
        if (!canUseModelLibrary(scene) || readingModels || importingModel || pendingModelScene != 0) return;
        readingModels = true;
        modelPicker.loadModel(id, model -> {
            readingModels = false;
            if (canUseModelLibrary(scene) && editor.armImportedModel(model)) return;
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(this, R.string.game_3d_model_library_stale, Toast.LENGTH_LONG).show();
            }
        }, () -> modelLibraryError(scene, R.string.game_3d_model_library_invalid));
    }

    private boolean canUseModelLibrary(int scene) {
        return !readOnly && !isFinishing() && !isDestroyed() && editor != null && modelPicker != null
                && activeSceneId == scene;
    }

    private void modelLibraryError(int scene, int message) {
        readingModels = false;
        if (canUseModelLibrary(scene)) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    Game3DHudImageAssets hudImages() { return hudImageStore; }

    void pickCharacterModel(int id) {
        var target = characterTarget(id);
        if (target == null || characterImportBusy() || !flushForNavigation()) return;
        pendingCharacterTarget = target;
        try {
            pickCharacterDocument.launch(Game3DModelPicker.mimeTypes());
        } catch (RuntimeException unavailable) {
            pendingCharacterTarget = null;
            characterMessage("Não foi possível abrir o seletor de GLB.");
        }
    }

    private void onPickedCharacterModel(@Nullable Uri selection) {
        var target = pendingCharacterTarget;
        pendingCharacterTarget = null;
        if (selection == null || target == null || !matchesCharacterTarget(target)) return;
        var store = characterModelStore;
        Context application = getApplicationContext();
        readCharacterModel(target, () -> {
            if (!ContentResolver.SCHEME_CONTENT.equals(selection.getScheme())
                    || selection.getAuthority() == null || !DocumentsContract.isDocumentUri(application, selection)) {
                throw new IOException("Escolha o arquivo pelo seletor de documentos do Android.");
            }
            InputStream input;
            try {
                input = application.getContentResolver().openInputStream(selection);
            } catch (IOException | RuntimeException inaccessible) {
                throw new IOException("Não foi possível abrir o GLB selecionado.", inaccessible);
            }
            if (input == null) throw new IOException("Não foi possível abrir o GLB selecionado.");
            try (input) {
                return store.importGlb(input);
            }
        }, "Não foi possível importar o GLB animado.");
    }

    private CharacterTarget characterTarget(int id) {
        if (activeSceneId == 0 || characterModelStore == null || readOnly || editor == null
                || isFinishing() || isDestroyed() || !editor.canEditCharacterAppearance(id)) return null;
        var visual = document.getObject(id).get("character_visual");
        return new CharacterTarget(activeSceneId, id, visual == null ? "" : visual.toString());
    }

    private boolean matchesCharacterTarget(CharacterTarget target) {
        return activeSceneId == target.scene() && target.equals(characterTarget(target.id()));
    }

    private boolean characterImportBusy() {
        if (!readingCharacterModel && pendingCharacterTarget == null) return false;
        characterMessage("Já existe um GLB de personagem sendo selecionado ou importado.");
        return true;
    }

    private interface CharacterModelRead { Game3DCharacterAssets.Asset run() throws IOException; }

    private void readCharacterModel(CharacterTarget target, CharacterModelRead read, String fallback) {
        if (!matchesCharacterTarget(target) || characterImportBusy()) return;
        String visit = editor.characterEditVisit();
        readingCharacterModel = true;
        try {
            CHARACTER_IO.execute(() -> {
                Game3DCharacterAssets.Asset asset;
                try {
                    asset = read.run();
                } catch (IOException | RuntimeException invalid) {
                    // Exact IOExceptions without a cause come from validation; provider/filesystem internals stay private.
                    String detail = invalid.getClass() == IOException.class && invalid.getCause() == null
                            ? invalid.getMessage() : null;
                    runOnUiThread(() -> {
                        readingCharacterModel = false;
                        if (matchesCharacterTarget(target) && visit.equals(editor.characterEditVisit())) {
                            characterMessage(detail == null ? fallback : detail);
                        }
                    });
                    return;
                }
                runOnUiThread(() -> {
                    readingCharacterModel = false;
                    if (!matchesCharacterTarget(target) || !visit.equals(editor.characterEditVisit())) return;
                    editor.applyCharacterAppearance(target.id(), asset);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            readingCharacterModel = false;
            characterMessage("O importador está ocupado. Tente novamente.");
        }
    }

    private void characterMessage(String detail) {
        Toast.makeText(this, detail, Toast.LENGTH_LONG).show();
    }

    boolean pickHudImage(int x, int y) {
        if (readOnly || hudImageStore == null || editor == null || !editor.beforeOpeningBlocks()) return false;
        if (!Game3DHudImageAndroidDecoder.isSupported()) {
            hudImageMessage("Importar Imagem HUD requer Android 9 ou mais recente.");
            return false;
        }
        if (imageImportBusy()) {
            hudImageMessage("Já existe uma imagem sendo selecionada ou importada.");
            return false;
        }
        pendingImageScene = activeSceneId;
        pendingImageX = x;
        pendingImageY = y;
        try {
            pickImageDocument.launch(new String[]{"image/png", "image/jpeg", "image/webp"});
            return true;
        } catch (RuntimeException unavailable) {
            pendingImageScene = 0;
            hudImageMessage("Não foi possível abrir o seletor de imagens.");
            return false;
        }
    }

    private void onPickedHudImage(@Nullable Uri uri) {
        final int owningScene = pendingImageScene;
        final int x = pendingImageX, y = pendingImageY;
        pendingImageScene = 0;
        if (uri == null || readOnly || editor == null || owningScene == 0 || activeSceneId != owningScene) return;
        if (!"content".equals(uri.getScheme())) {
            hudImageMessage("Escolha a imagem pelo seletor de documentos do Android.");
            return;
        }
        final var store = hudImageStore;
        final var resolver = getApplicationContext().getContentResolver();
        importingHudImage = true;
        HUD_IMAGE_IO.execute(() -> {
            Game3DHudImageAssets.Asset image;
            try (var input = resolver.openInputStream(uri)) {
                image = store.importImage(input);
            } catch (IOException | RuntimeException invalid) {
                runOnUiThread(() -> {
                    importingHudImage = false;
                    if (!isDestroyed() && !isFinishing() && activeSceneId == owningScene) {
                        String message = invalid instanceof IOException && invalid.getCause() == null
                                ? invalid.getMessage() : null;
                        hudImageMessage(message == null ? "Não foi possível importar a Imagem HUD." : message);
                    }
                });
                return;
            }
            runOnUiThread(() -> {
                importingHudImage = false;
                if (isDestroyed() || isFinishing() || readOnly || editor == null) return;
                if (activeSceneId == owningScene && editor.armImportedHudImage(image, x, y)) return;
                hudImageMessage("A imagem não foi inserida porque a cena ou o editor mudou.");
            });
        });
    }

    void pickSurfaceTexture(int id) {
        var target = surfaceTextureTarget(id);
        if (target == null || imageImportBusy() || !editor.beforeOpeningBlocks()) return;
        if (!Game3DHudImageAndroidDecoder.isSupported()) {
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_android));
            return;
        }
        pendingSurfaceTexture = target;
        try {
            pickSurfaceTextureDocument.launch(new String[]{"image/png", "image/jpeg"});
        } catch (RuntimeException unavailable) {
            pendingSurfaceTexture = null;
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_picker_error));
        }
    }

    private boolean imageImportBusy() {
        return importingHudImage || pendingImageScene != 0 || pendingSurfaceTexture != null;
    }

    private SurfaceTextureTarget surfaceTextureTarget(int id) {
        if (activeSceneId == 0 || hudImageStore == null || readOnly || editor == null || isFinishing()
                || isDestroyed() || !editor.canEditSurfaceTexture(id)) return null;
        var texture = document.getObject(id).get("surface_texture");
        return new SurfaceTextureTarget(activeSceneId, id, editor.surfaceTextureEditVisit(),
                editor.surfaceTextureEditRevision(), texture == null ? "" : texture.toString());
    }

    private void onPickedSurfaceTexture(@Nullable Uri uri) {
        var target = pendingSurfaceTexture;
        pendingSurfaceTexture = null;
        if (uri == null || isFinishing() || isDestroyed()) return;
        if (target == null) {
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_reselect));
            return;
        }
        if (!target.equals(surfaceTextureTarget(target.id()))) {
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_cancelled));
            return;
        }
        Context application = getApplicationContext();
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) || uri.getAuthority() == null
                || !DocumentsContract.isDocumentUri(application, uri)) {
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_picker_error));
            return;
        }
        var store = hudImageStore;
        JsonObject scene = document.snapshot();
        importingHudImage = true;
        try {
            HUD_IMAGE_IO.execute(() -> {
                Game3DHudImageAssets.Asset asset;
                boolean fits;
                try (var input = application.getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException();
                    asset = store.importSurfaceTexture(input);
                    fits = store.surfaceTextureFits(scene, target.id(), asset);
                } catch (IOException | RuntimeException invalid) {
                    runOnUiThread(() -> {
                        importingHudImage = false;
                        if (target.equals(surfaceTextureTarget(target.id()))) {
                            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_invalid));
                        }
                    });
                    return;
                }
                runOnUiThread(() -> {
                    importingHudImage = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (!target.equals(surfaceTextureTarget(target.id()))) {
                        surfaceTextureMessage(getString(R.string.game_3d_surface_texture_cancelled));
                    } else if (!fits) {
                        surfaceTextureMessage(getString(R.string.game_3d_surface_texture_budget));
                    } else if (!editor.applySurfaceTexture(target.id(), asset)) {
                        surfaceTextureMessage(getString(R.string.game_3d_surface_texture_cancelled));
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            importingHudImage = false;
            surfaceTextureMessage(getString(R.string.game_3d_surface_texture_invalid));
        }
    }

    private void surfaceTextureMessage(String detail) {
        Toast.makeText(this, detail, Toast.LENGTH_LONG).show();
    }

    private void hudImageMessage(String detail) {
        Toast.makeText(this, detail, Toast.LENGTH_LONG).show();
    }

    private void onPickedModel(@Nullable Uri selection) {
        final int owningScene = pendingModelScene;
        pendingModelScene = 0;
        if (selection == null || readOnly || modelPicker == null || owningScene == 0
                || activeSceneId != owningScene) return;
        importingModel = true;
        modelPicker.importSelection(selection, new Game3DModelImportJob.Callback() {
            @Override public void imported(Game3DModelAssets.Asset model) {
                importingModel = false;
                if (isFinishing() || isDestroyed() || readOnly || editor == null) return;
                if (activeSceneId == owningScene && editor.armImportedModel(model)) return;
                Toast.makeText(Game3DEditorActivity.this, R.string.game_3d_model_stale, Toast.LENGTH_LONG).show();
            }

            @Override public void failed(IOException error) {
                importingModel = false;
                if (!isFinishing() && !isDestroyed() && activeSceneId == owningScene) {
                    showImportError(error.getMessage());
                }
            }
        });
    }

    private void showImportError(String detail) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.game_3d_model_import_error)
                .setMessage(detail == null ? getString(R.string.game_3d_model_picker_error) : detail)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void refreshLegacySourceCard() {
        if (legacySourceCard != null) {
            legacySourceCard.setVisibility(scenes != null && scenes.hasLegacySource() ? View.VISIBLE : View.GONE);
        }
    }

    private void openSourceManager() {
        if (readOnly || scenes == null || editor == null || !editor.beforeOpeningBlocks()
                || pendingBlockSceneId != 0) return;
        if (flushForNavigation()) launchSourceManager();
    }

    private void launchSourceManager() {
        final int sceneId = activeSceneId;
        var targets = new ArrayList<GameSourceDialog.Target>();
        for (var object : document.objects()) {
            if (!Game3DBlockCatalog.acceptsObjectShape("move_xyz", object.get("shape").getAsString())) continue;
            targets.add(new GameSourceDialog.Target(object.get("id").getAsInt(), object.get("name").getAsString()));
        }
        var events = Game3DBlockCatalog.events().stream()
                .map(event -> new GameSourceDialog.Event(event.id(), switch (event.id()) {
                    case "start" -> getString(R.string.game_3d_source_start);
                    case "update" -> getString(R.string.game_3d_source_update);
                    default -> event.title();
                }))
                .filter(event -> !scenes.readSource(sceneId, event.id()).isEmpty()).toList();
        if (events.isEmpty()) {
            new MaterialAlertDialogBuilder(this).setTitle(R.string.game_3d_legacy_source_title)
                    .setMessage(R.string.game_3d_legacy_source_other_scene)
                    .setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        GameSourceDialog.showManager(this, currentSceneTitle(), events, targets, new GameSourceDialog.Events() {
            @Override public String load(String event) { return scenes.readSource(sceneId, event); }

            @Override public void apply(String event, String source) throws IOException {
                if (isFinishing() || readOnly || activeSceneId != sceneId || hasSceneChanges()) throw new IOException();
                if (source.equals(scenes.readSource(sceneId, event))) return;
                var draft = scenes.copy();
                draft.writeSource(sceneId, event, source);
                saveProjectDraft(draft);
                refreshLegacySourceCard();
            }
        });
    }

    void openBlocks(String event) {
        if (readOnly || editor == null || Game3DBlockCatalog.findEvent(event) == null
                || !editor.beforeOpeningBlocks() || pendingBlockSceneId != 0) return;
        if (flushForNavigation()) launchBlocks(event);
    }

    private JsonArray blockObjects() {
        JsonArray objects = new JsonArray();
        for (JsonObject object : document.objects()) {
            JsonObject summary = new JsonObject();
            summary.add("id", object.get("id"));
            summary.add("name", object.get("name"));
            summary.add("shape", object.get("shape"));
            if (object.has("character_visual")) {
                summary.add("character_asset", object.getAsJsonObject("character_visual").get("asset_id"));
            }
            objects.add(summary);
        }
        return objects;
    }

    private String blockBase(String event, String program, String objects) {
        // Preserve the fingerprint used by existing durable drafts.
        return Game3DBlockDraftStore.fingerprint("3d-block-draft-base-v1\n" + program + "\n"
                + objects + "\n" + document.floatingForEvent(event));
    }

    private void launchBlocks(String event) {
        int characterId = 0;
        JsonArray objects = blockObjects();
        for (var row : objects) {
            JsonObject object = row.getAsJsonObject();
            if ("character".equals(object.get("shape").getAsString())) characterId = object.get("id").getAsInt();
        }
        JsonArray destinations = new JsonArray();
        for (var scene : scenes.listScenes()) {
            if (scene.id() == activeSceneId) continue;
            var summary = new JsonObject();
            summary.addProperty("id", scene.id());
            summary.addProperty("name", scene.name());
            destinations.add(summary);
        }
        JsonObject input = new JsonObject();
        input.add("program", document.getProgram());
        input.add("objects", objects);
        input.add("scenes", destinations);
        pendingBlockSceneId = activeSceneId;
        pendingBlockEvent = event;
        pendingBlockBase = blockBase(event, input.get("program").toString(), objects.toString());
        pendingBlockTransfer = java.util.UUID.randomUUID().toString();
        try {
            Game3DBlockTransfer.write(this, pendingBlockTransfer, false, input.toString());
            editBlocks.launch(new Intent(this, Game3DNativeBlocksActivity.class)
                    .putExtra(Game3DBlockTransfer.EXTRA, pendingBlockTransfer)
                    .putExtra(Game3DNativeBlocksActivity.EXTRA_EVENT, event)
                    .putExtra(Game3DNativeBlocksActivity.EXTRA_DRAFT_PROJECT, projectId)
                    .putExtra(Game3DNativeBlocksActivity.EXTRA_DRAFT_SCENE, activeSceneId)
                    .putExtra(Game3DNativeBlocksActivity.EXTRA_DRAFT_BASE, pendingBlockBase)
                    .putExtra(Game3DNativeBlocksActivity.EXTRA_CHARACTER_ID, characterId));
        } catch (RuntimeException unavailable) {
            Game3DBlockTransfer.clear(this, pendingBlockTransfer);
            pendingBlockTransfer = null;
            pendingBlockSceneId = 0;
            pendingBlockEvent = null;
            pendingBlockBase = null;
            sceneOperationFailed();
        }
    }

    String currentSceneTitle() {
        if (scenes != null) for (var scene : scenes.listScenes()) if (scene.id() == activeSceneId) return scene.name();
        return getString(R.string.game_3d_scene_current);
    }

    private void openProjectScenes(@Nullable Bundle state, Path legacyPath) {
        exportScenePath = legacyPath.resolveSibling("scenegraph-v4.json");
        collectionPath = legacyPath.resolveSibling("scene-collection-v1.json");
        if (Files.exists(collectionPath, LinkOption.NOFOLLOW_LINKS)) {
            try {
                scenes = GameSourceProject3d.open(collectionPath);
                hasSavedCollection = true;
            } catch (IOException invalid) {
                readOnly = true;
            }
        } else {
            if (Files.exists(exportScenePath, LinkOption.NOFOLLOW_LINKS)) {
                readOnly = !document.open(exportScenePath);
                if (!readOnly) savedSingleSource = exportScenePath;
            } else if (Files.exists(legacyPath, LinkOption.NOFOLLOW_LINKS)) {
                readOnly = !document.openLegacy(legacyPath);
                if (!readOnly) savedSingleSource = legacyPath;
            }
            // Import the existing project in memory only; don't overwrite its old scene file.
            if (!readOnly) {
                var canonical = new Game3DSceneCollection();
                readOnly = !canonical.fromSingle(projectName, document)
                        && !canonical.fromSingle(getString(R.string.game_3d_scene_default), document);
                if (!readOnly) scenes = GameSourceProject3d.fromCollection(canonical.snapshot());
            }
        }
        if (readOnly) return;
        int restored = state == null ? 0 : state.getInt(STATE_ACTIVE_SCENE, 0);
        activeSceneId = scenes.readScene(restored) != null ? restored : scenes.initialId();
        JsonObject first = scenes.readScene(activeSceneId);
        readOnly = first == null || !document.load(first, scenes.readFloatingScene(activeSceneId));
        if (!readOnly) savedCollection = scenes.visualCollection();
    }

    boolean hasSceneChanges() {
        return !readOnly && scenes != null
                && (acceptedBlockDraft != null || unsavedFloatingBlocks || savedCollection == null || !savedCollection.equals(scenes.visualCollection())
                || !document.snapshot().equals(scenes.readScene(activeSceneId))
                || !scenes.matchesFloating(activeSceneId, document));
    }

    void scheduleAutosave() {
        if (!discardUnsavedOnExit) autosave.changed();
    }

    private void showAutosaveFailure() {
        if (warnedAutosaveFailure || isFinishing() || isDestroyed()) return;
        warnedAutosaveFailure = true;
        Toast.makeText(this, "Não foi possível salvar. As alterações continuam abertas.", Toast.LENGTH_LONG).show();
    }

    private boolean flushForNavigation() {
        warnedAutosaveFailure = false;
        return autosave.flush();
    }

    boolean saveScenes() {
        if (readOnly || scenes == null || collectionPath == null) return false;
        try {
            var draft = scenes.copy();
            if (!draft.replaceEditorScene(activeSceneId, document.snapshot(), document.floatingSnapshot())) return false;
            saveProjectDraft(draft);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private void saveProjectDraft(GameSourceProject3d draft) throws IOException {
        draft.save(collectionPath);
        scenes = draft;
        savedCollection = draft.visualCollection();
        hasSavedCollection = true;
        unsavedFloatingBlocks = false;
        warnedAutosaveFailure = false;
        if (acceptedBlockDraft != null) {
            BlockDraftReceipt receipt = acceptedBlockDraft;
            acceptedBlockDraft = null;
            try {
                new Game3DBlockDraftStore(getFilesDir().toPath()).delete(
                        receipt.scope(), receipt.base(), receipt.generation());
            } catch (IOException | RuntimeException cleanupFailed) {
                // Save already succeeded. A newer/invalid checkpoint must remain untouched.
                android.util.Log.w("Game3DEditor", "Não foi possível encerrar o rascunho de blocos", cleanupFailed);
            }
        }
    }

    private boolean captureActiveScene() {
        if (readOnly) return false;
        boolean floatingChanged = !scenes.matchesFloating(activeSceneId, document);
        if (!scenes.replaceEditorScene(activeSceneId, document.snapshot(), document.floatingSnapshot())) return false;
        // A switch can capture islands from a different scene than the one saved next.
        unsavedFloatingBlocks |= floatingChanged;
        return true;
    }

    private boolean loadScene(int id, boolean capture) {
        if (id == activeSceneId) return true;
        JsonObject target = scenes.readScene(id);
        if (target == null || (capture && !captureActiveScene())
                || !document.load(target, scenes.readFloatingScene(id))) return false;
        activeSceneId = id;
        editor.sceneChanged();
        scheduleAutosave();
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
                            int id = scenes.createScene(name);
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
            if (!scenes.renameScene(item.id(), name)) sceneOperationFailed();
            else {
                editor.refreshSceneLabel();
                scheduleAutosave();
            }
        }));
        titles.add(getString(R.string.game_3d_scene_duplicate));
        actions.add(() -> requestSceneName(R.string.game_3d_scene_duplicate, "", name -> {
            if (!captureActiveScene()) { sceneOperationFailed(); return; }
            int duplicate = scenes.duplicateScene(item.id(), name);
            if (duplicate == 0 || !loadScene(duplicate, false)) sceneOperationFailed();
        }));
        if (item.id() != scenes.initialId()) {
            titles.add(getString(R.string.game_3d_scene_set_initial));
            actions.add(() -> {
                if (!scenes.makeInitial(item.id())) sceneOperationFailed();
                else {
                    editor.refreshSceneLabel();
                    scheduleAutosave();
                }
            });
        }
        if (scenes.listScenes().size() > 1) {
            titles.add(getString(R.string.game_3d_scene_delete));
            actions.add(() -> new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.game_3d_scene_delete)
                    .setMessage(getString(R.string.game_3d_scene_delete_body, item.name()))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.game_3d_scene_delete, (dialog, which) -> {
                        if (!captureActiveScene()) {
                            sceneOperationFailed();
                            return;
                        }
                        if (scenes.hasInboundSceneReferences(item.id())) {
                            Toast.makeText(this, R.string.game_3d_scene_delete_referenced, Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (!scenes.deleteScene(item.id())) sceneOperationFailed();
                        else if (item.id() == activeSceneId) {
                            if (!loadScene(scenes.initialId(), false)) sceneOperationFailed();
                        } else {
                            document.pruneHistoryForDeletedScene(item.id());
                            editor.refreshSceneLabel();
                            scheduleAutosave();
                        }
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
        pendingBlockEvent = state == null ? null : state.getString(STATE_BLOCK_EVENT);
        pendingBlockBase = state == null ? null : state.getString(STATE_BLOCK_BASE);
        pendingBlockTransfer = state == null ? null : state.getString(Game3DBlockTransfer.EXTRA);
        pendingModelScene = state == null ? 0 : state.getInt(STATE_MODEL_SCENE, 0);
        if (state != null) {
            int scene = state.getInt(STATE_CHARACTER_SCENE, 0);
            int id = state.getInt(STATE_CHARACTER_ID, 0);
            String appearance = state.getString(STATE_CHARACTER_APPEARANCE);
            if (scene > 0 && id > 0 && appearance != null && appearance.length() <= 160) {
                pendingCharacterTarget = new CharacterTarget(scene, id, appearance);
            }
        }
        pendingImageScene = state == null ? 0 : state.getInt(STATE_IMAGE_SCENE, 0);
        pendingImageX = state == null ? -1 : state.getInt(STATE_IMAGE_X, -1);
        pendingImageY = state == null ? -1 : state.getInt(STATE_IMAGE_Y, -1);
        projectId = getIntent().getStringExtra("sc_id");
        if (projectId != null && projectId.matches("[0-9]{1,18}")) {
            File directory = new File(WorkspacePathManager.b(projectId));
            if (new File(WorkspacePathManager.c(projectId), "project").isFile()
                    && (directory.isDirectory() || directory.mkdirs())) {
                scenePath = new File(directory, "scene3d.json").getAbsolutePath();
                modelAssets = new Game3DModelAssets(directory.toPath());
                hudImageStore = new Game3DHudImageAssets(directory.toPath(), new Game3DHudImageAndroidDecoder());
                characterModelStore = new Game3DCharacterAssets(directory.toPath());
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
        if (!readOnly) modelPicker = new Game3DModelPicker(this, collectionPath.getParent());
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
        if (viewportBridge == null) viewportBridge = new Game3DViewportBridge(godot, modelAssets, hudImageStore, characterModelStore);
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
        if (flushForNavigation()) {
            finish();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Não foi possível salvar")
                .setMessage("As alterações continuam abertas. Você pode tentar de novo ou sair sem salvar.")
                .setNegativeButton(R.string.common_word_cancel, null)
                .setNeutralButton(R.string.game_3d_exit_discard, (dialog, which) -> {
                    discardUnsavedOnExit = true;
                    autosave.cancel();
                    finish();
                })
                .setPositiveButton("Tentar de novo", (dialog, which) -> requestEditorClose())
                .show();
    }

    @Override
    protected void onPause() {
        if (!discardUnsavedOnExit) autosave.flush();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        autosave.cancel();
        if (modelPicker != null) modelPicker.close();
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
                refreshLegacySourceCard();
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

        if (!readOnly) {
            var glb = DesignDrawerItemBinding.inflate(getLayoutInflater(), drawerItems, false);
            glb.getRoot().setStrokeWidth(0);
            glb.imgIcon.setImageResource(R.drawable.ic_mtrl_file_present);
            glb.tvRootTitle.setText(R.string.game_3d_model_import_title);
            glb.tvSubTitle.setText(R.string.game_3d_model_import_description);
            glb.getRoot().setOnClickListener(v -> {
                drawer.closeDrawer(GravityCompat.END);
                pickGlbModel();
            });
            drawerItems.addView(glb.getRoot());

            var library = DesignDrawerItemBinding.inflate(getLayoutInflater(), drawerItems, false);
            library.getRoot().setStrokeWidth(0);
            library.imgIcon.setImageResource(R.drawable.ic_mtrl_file_present);
            library.tvRootTitle.setText(R.string.game_3d_model_library_title);
            library.tvSubTitle.setText(R.string.game_3d_model_library_description);
            library.getRoot().setOnClickListener(v -> {
                drawer.closeDrawer(GravityCompat.END);
                openModelLibrary();
            });
            drawerItems.addView(library.getRoot());

            var source = DesignDrawerItemBinding.inflate(getLayoutInflater(), drawerItems, false);
            source.getRoot().setStrokeWidth(0);
            source.imgIcon.setImageResource(R.drawable.ic_mtrl_code);
            source.tvRootTitle.setText(R.string.game_3d_legacy_source_title);
            source.tvSubTitle.setText(R.string.game_3d_legacy_source_description);
            source.getRoot().setOnClickListener(v -> {
                drawer.closeDrawer(GravityCompat.END);
                openSourceManager();
            });
            legacySourceCard = source.getRoot();
            drawerItems.addView(legacySourceCard);
            refreshLegacySourceCard();
        }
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
        if (!discardUnsavedOnExit) autosave.flush();
        state.putBoolean(STATE_EXPORT_PICKER, exportPickerPending);
        state.putString(STATE_EXPORT_STAGE, preparedExportName);
        state.putInt(STATE_ACTIVE_SCENE, activeSceneId);
        state.putInt(STATE_BLOCK_SCENE, pendingBlockSceneId);
        state.putString(STATE_BLOCK_EVENT, pendingBlockEvent);
        state.putString(STATE_BLOCK_BASE, pendingBlockBase);
        state.putString(Game3DBlockTransfer.EXTRA, pendingBlockTransfer);
        state.putInt(STATE_MODEL_SCENE, pendingModelScene);
        if (pendingCharacterTarget != null) {
            state.putInt(STATE_CHARACTER_SCENE, pendingCharacterTarget.scene());
            state.putInt(STATE_CHARACTER_ID, pendingCharacterTarget.id());
            state.putString(STATE_CHARACTER_APPEARANCE, pendingCharacterTarget.appearance());
        }
        state.putInt(STATE_IMAGE_SCENE, pendingImageScene);
        state.putInt(STATE_IMAGE_X, pendingImageX);
        state.putInt(STATE_IMAGE_Y, pendingImageY);
        super.onSaveInstanceState(state);
    }

    private void chooseExportDestination(String projectId) {
        if (exportPickerPending || EXPORT_WRITING.get()) {
            Toast.makeText(this, R.string.game_3d_export_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        if (readOnly || !flushForNavigation()) return;
        // A pre-canonical blank project has no export file until it is first persisted.
        if (!hasSavedCollection && savedSingleSource == null && !saveScenes()) {
            showAutosaveFailure();
            return;
        }
        final boolean collection = hasSavedCollection;
        final Path source = collection ? collectionPath : savedSingleSource;
        if (source == null || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            Toast.makeText(this, R.string.game_3d_export_failed, Toast.LENGTH_LONG).show();
            return;
        }
        if (!EXPORT_WRITING.compareAndSet(false, true)) {
            Toast.makeText(this, R.string.game_3d_export_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        // Build one validated, immutable private ZIP before offering a destination. No subsequent
        // editor selection or save can change the bytes associated with this picker request.
        Context context = getApplicationContext();
        var snapshot = collection ? scenes.copy() : null;
        EXPORT_IO.execute(() -> prepareExport(context, projectId, source, snapshot));
    }

    private void prepareExport(Context context, String projectId, Path savedSource, GameSourceProject3d snapshot) {
        String sourceError = null;
        File zip = null;
        int failure = R.string.game_3d_export_failed;
        boolean built = false;
        try {
            String token = UUID.randomUUID().toString().replace("-", "");
            zip = Files.createFile(context.getCacheDir().toPath()
                    .resolve("game3d-prepared-" + token + ".zip")).toFile();
            if (snapshot != null) {
                var runtime = new Game3DSceneCollection();
                if (!runtime.load(snapshot.runtimeCollection())) throw new GodotProjectArchive.InvalidSceneException();
                GodotSceneCollectionArchive.write(zip.toPath(), runtime, context.getAssets()::open,
                        savedSource.getParent(), context.getCacheDir().toPath(), hudImageStore);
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
        } catch (IllegalArgumentException invalid) {
            sourceError = invalid.getMessage();
        } catch (IOException | RuntimeException ignored) {
            // No external destination has been created yet.
        } finally {
            if (!built && zip != null) zip.delete();
        }
        File prepared = built ? zip : null;
        int error = failure;
        String scriptFailure = sourceError;
        runOnUiThread(() -> {
            EXPORT_WRITING.set(false);
            if (isFinishing() || isDestroyed()) {
                if (prepared != null) prepared.delete();
            } else if (prepared != null) {
                launchExportPicker(projectId, prepared);
            } else if (scriptFailure != null) {
                GameSourceDialog.showError(this, scriptFailure);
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
