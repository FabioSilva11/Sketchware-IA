package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Export preflight and streaming ZIP entries for exactly the models referenced by saved scenes. */
final class Game3DModelArchiveAssets {
    static final int MAX_ASSETS = 64;
    static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;

    private Game3DModelArchiveAssets() {}

    static Prepared prepareSingle(Path projectDirectory, JsonObject canonicalScene, Path privateStageDirectory)
            throws IOException {
        if (canonicalScene == null) throw new GodotProjectArchive.InvalidSceneException();
        return prepare(projectDirectory, List.of(canonicalScene), privateStageDirectory);
    }

    static Prepared prepareCollection(Path projectDirectory, Game3DSceneCollection canonicalCollection,
                                      Path privateStageDirectory) throws IOException {
        if (canonicalCollection == null) throw new GodotProjectArchive.InvalidSceneException();
        List<JsonObject> scenes = new ArrayList<>();
        for (var entry : canonicalCollection.listScenes()) scenes.add(canonicalCollection.readScene(entry.id()));
        return prepare(projectDirectory, scenes, privateStageDirectory);
    }

    /** Call before creating/writing the output archive. The stage root must be app-private storage. */
    static Prepared prepare(Path projectDirectory, Collection<JsonObject> canonicalScenes,
                            Path privateStageDirectory) throws IOException {
        return prepare(projectDirectory, canonicalScenes, privateStageDirectory, MAX_ASSETS, MAX_TOTAL_BYTES);
    }

    /** Lower test/export limits cannot widen the product defaults. */
    static Prepared prepare(Path projectDirectory, Collection<JsonObject> canonicalScenes,
                            Path privateStageDirectory, int maxAssets, long maxBytes) throws IOException {
        if (maxAssets < 0 || maxAssets > MAX_ASSETS || maxBytes < 0 || maxBytes > MAX_TOTAL_BYTES) {
            throw new IllegalArgumentException("Limite inválido para os modelos da exportação.");
        }
        if (canonicalScenes == null || canonicalScenes.isEmpty() || canonicalScenes.size() > Game3DSceneCollection.MAX_SCENES) {
            throw new GodotProjectArchive.InvalidSceneException();
        }
        // Validate the bounded scene envelope before touching storage. Only canonical records count:
        // no filesystem scan, names/settings/tags never interpreted as references.
        var ids = new TreeSet<String>();
        for (JsonObject scene : canonicalScenes) {
            GodotSceneGraphValidator.validate(scene);
            for (var item : scene.getAsJsonArray("objects")) {
                JsonObject record = item.getAsJsonObject();
                if ("model".equals(record.get("shape").getAsString())) {
                    ids.add(record.get("asset_id").getAsString());
                }
                if (ids.size() > maxAssets) throw new IOException("A exportação contém modelos demais.");
            }
        }
        if (ids.isEmpty()) return new Prepared(null, List.of(), 0);
        if (projectDirectory == null || privateStageDirectory == null
                || !Files.isDirectory(privateStageDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pasta temporária de exportação indisponível.");
        }
        Path stage = Files.createTempDirectory(privateStageDirectory, "game3d-models-");
        List<Entry> entries = new ArrayList<>();
        long bytes = 0;
        try {
            Game3DModelAssets source = new Game3DModelAssets(projectDirectory);
            for (String id : ids) {
                int length = stageAsset(source, stage, id, maxBytes - bytes);
                bytes += length;
                entries.add(new Entry(id, length));
            }
            return new Prepared(stage, List.copyOf(entries), bytes);
        } catch (IOException | RuntimeException failure) {
            try { deleteStage(stage); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static int stageAsset(Game3DModelAssets source, Path stage, String id, long available) throws IOException {
        // read() validates the digest and entire GLB over the same bounded bytes later sent to ZIP.
        // This array is dropped on return; other models are staged to disk, not retained in memory.
        byte[] verified;
        try {
            verified = source.read(id);
        } catch (IOException corruptedOrMissing) {
            throw new IOException("Um modelo referenciado está ausente ou inválido (" + id + ").", corruptedOrMissing);
        }
        if (verified.length > available) throw new IOException("Os modelos excedem o tamanho permitido na exportação.");
        Files.write(stage.resolve(filename(id)), verified, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        return verified.length;
    }

    private static String filename(String id) {
        if (!Game3DModelAssets.isAssetId(id)) throw new IllegalArgumentException("Identificador de modelo inválido.");
        return id + ".glb";
    }

    private static void deleteStage(Path stage) throws IOException {
        if (stage == null || !Files.isDirectory(stage, LinkOption.NOFOLLOW_LINKS)) return;
        IOException failure = null;
        try (var files = Files.newDirectoryStream(stage)) {
            for (Path file : files) {
                try { Files.deleteIfExists(file); }
                catch (IOException error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
        }
        try { Files.deleteIfExists(stage); }
        catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        if (failure != null) throw failure;
    }

    private record Entry(String id, long size) {}

    /** Owns its staging directory. Closing this does not close the caller-controlled ZIP stream. */
    static final class Prepared implements AutoCloseable {
        private final Path stage;
        private final List<Entry> entries;
        private final long totalBytes;
        private boolean closed;

        private Prepared(Path stage, List<Entry> entries, long totalBytes) {
            this.stage = stage;
            this.entries = entries;
            this.totalBytes = totalBytes;
        }

        int count() { return entries.size(); }
        long totalBytes() { return totalBytes; }

        synchronized void writeTo(ZipOutputStream zip) throws IOException {
            if (closed) throw new IOException("A preparação de modelos já foi encerrada.");
            byte[] buffer = new byte[8192];
            for (Entry entry : entries) {
                String file = filename(entry.id());
                Path cached = stage.resolve(file);
                if (!Files.isRegularFile(cached, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Modelo temporário de exportação indisponível.");
                }
                try (InputStream input = Files.newInputStream(cached, LinkOption.NOFOLLOW_LINKS)) {
                    ZipEntry member = new ZipEntry(Game3DModelAssets.DIRECTORY + "/" + file);
                    member.setSize(entry.size());
                    member.setTime(0L);
                    zip.putNextEntry(member);
                    long size = 0;
                    for (int read; (read = input.read(buffer)) != -1; ) {
                        size += read;
                        if (size > entry.size()) throw new IOException("Modelo temporário mudou durante a exportação.");
                        zip.write(buffer, 0, read);
                    }
                    if (size != entry.size()) throw new IOException("Modelo temporário incompleto.");
                    zip.closeEntry();
                }
            }
        }

        @Override public synchronized void close() throws IOException {
            if (closed) return;
            deleteStage(stage);
            closed = true;
        }
    }
}
