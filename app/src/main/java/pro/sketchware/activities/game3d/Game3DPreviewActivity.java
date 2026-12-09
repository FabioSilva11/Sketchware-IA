package pro.sketchware.activities.game3d;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.gson.JsonObject;

import org.godotengine.godot.Godot;
import org.godotengine.godot.GodotActivity;
import org.godotengine.godot.plugin.GodotPlugin;
import org.godotengine.godot.plugin.UsedByGodot;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import pro.sketchware.R;
import pro.sketchware.workspace.WorkspacePathManager;

/** A private playtest surface. The live editor stays paused in its own process. */
public final class Game3DPreviewActivity extends GodotActivity {
    private static final String TOKEN = "preview_token";
    private static final String PROJECT = "preview_project";
    private static final String START_SCENE = "preview_start_scene";
    private static final long MAX_AGE_MS = 86_400_000L;
    private String snapshot = "";
    private String collectionSnapshot = "";
    private int previewSceneId;
    private Path snapshotFile;
    private Game3DModelAssets models;
    private Game3DHudImageAssets images;
    private Game3DCharacterAssets characters;

    private static Path cache(Context context) {
        return context.getCacheDir().toPath().resolve("game3d_playtest");
    }

    static Intent createIntent(Context context, JsonObject snapshot, int sceneId, String projectId) throws IOException {
        byte[] bytes = snapshot.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > Game3DSceneCollection.FILE_LIMIT) throw new IOException("Scene collection too large");
        var collection = new Game3DSceneCollection();
        if (!collection.load(snapshot) || collection.listScenes().stream().noneMatch(entry -> entry.id() == sceneId)) {
            throw new IOException("Invalid preview scene");
        }
        Path directory = Files.createDirectories(cache(context));
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid cache");
        try (var entries = Files.newDirectoryStream(directory, "*.json")) {
            for (Path entry : entries) {
                if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)
                        && System.currentTimeMillis() - Files.getLastModifiedTime(entry).toMillis() > MAX_AGE_MS) {
                    Files.deleteIfExists(entry);
                }
            }
        }
        String token = UUID.randomUUID().toString();
        Path file = directory.resolve(token + ".json");
        try (var out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            out.write(bytes);
        } catch (IOException error) {
            Files.deleteIfExists(file);
            throw error;
        }
        return new Intent(context, Game3DPreviewActivity.class).putExtra(TOKEN, token)
                .putExtra(PROJECT, projectId).putExtra(START_SCENE, sceneId);
    }

    @Override protected void onCreate(Bundle state) {
        String token = getIntent().getStringExtra(TOKEN);
        Path directory = cache(this);
        if (token != null && token.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            snapshotFile = directory.resolve(token + ".json");
            try {
                if (getIntent().hasExtra(START_SCENE)) {
                    int initialPreviewScene = getIntent().getIntExtra(START_SCENE, 0);
                    var collection = new Game3DSceneCollection();
                    if (collection.open(snapshotFile) && collection.listScenes().stream()
                            .anyMatch(entry -> entry.id() == initialPreviewScene)) {
                        collectionSnapshot = collection.snapshot().toString();
                        previewSceneId = initialPreviewScene;
                    }
                } else {
                    // Older pending intents carried a single scene. Validate it before any fallback.
                    snapshot = readLegacySingleScene(snapshotFile);
                }
            } catch (IOException | RuntimeException ignored) {
                // The failure path returns to the still-open editor without changing its data.
            }
        }
        String projectId = getIntent().getStringExtra(PROJECT);
        if (projectId != null && projectId.matches("[0-9]{1,18}")) {
            Path data = Path.of(WorkspacePathManager.b(projectId));
            if (Files.isDirectory(data, LinkOption.NOFOLLOW_LINKS)) {
                models = new Game3DModelAssets(data);
                images = new Game3DHudImageAssets(data, new Game3DHudImageAndroidDecoder());
                characters = new Game3DCharacterAssets(data);
            }
        }
        super.onCreate(state);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { finish(); }
        });
        hideBars();
        if (snapshot.isEmpty() && collectionSnapshot.isEmpty()) previewFailed();
    }

    private static String readLegacySingleScene(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return "";
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            var output = new ByteArrayOutputStream();
            var buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (output.size() + count > GodotSceneGraphValidator.MAX_BYTES) throw new IOException("Scene too large");
                output.write(buffer, 0, count);
            }
            return GodotSceneGraphValidator.parse(output.toByteArray()).toString();
        }
    }

    private void hideBars() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        var insets = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        insets.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        insets.hide(WindowInsetsCompat.Type.systemBars());
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void previewFailed() {
        if (isFinishing()) return;
        Toast.makeText(this, R.string.game_3d_playtest_failed, Toast.LENGTH_LONG).show();
        finish();
    }

    @Override protected void onDestroy() {
        if (isFinishing() && snapshotFile != null) {
            try { Files.deleteIfExists(snapshotFile); } catch (IOException ignored) { }
        }
        super.onDestroy();
    }

    @Override protected int getGodotAppLayout() {
        return R.layout.activity_game_3d_immersive_preview;
    }

    @NonNull @Override public Set<GodotPlugin> getHostPlugins(@NonNull Godot godot) {
        var plugins = new HashSet<>(super.getHostPlugins(godot));
        plugins.add(new RuntimeBridge(godot));
        return plugins;
    }

    public final class RuntimeBridge extends GodotPlugin {
        RuntimeBridge(Godot godot) { super(godot); }
        @NonNull @Override public String getPluginName() { return "Sketchware3DPlaytest"; }
        @UsedByGodot public byte[] character_bytes(String id) { return Game3DCharacterAssets.renderBytes(characters, id); }
        @UsedByGodot public byte[] model_bytes(String id) { return Game3DModelAssets.renderBytes(models, id); }
        @UsedByGodot public byte[] image_bytes(String id, String format) {
            return Game3DHudImageAssets.renderBytes(images, id, format);
        }
        @UsedByGodot public String scene_json() { return snapshot; }
        @UsedByGodot public String collection_json() { return collectionSnapshot; }
        @UsedByGodot public int preview_scene_id() { return previewSceneId; }
        @UsedByGodot public void playtest_failed() { runOnUiThread(Game3DPreviewActivity.this::previewFailed); }
    }
}
