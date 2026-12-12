package pro.sketchware.activities.game.model;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import pro.sketchware.filemanagers.ProjectResourceManager;
import pro.sketchware.workspace.ProjectDataManagerRegistry;
import pro.sketchware.workspace.WorkspacePathManager;

/**
 * Persistence and Sketchware project resource lookup for {@link GameProject}.
 * Uses atomic temp-file writes and a {@code .bak} safety copy to prevent silent project loss.
 */
public final class GameProjectRepository {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum AssetKind {
        IMAGE,
        SOUND,
        FONT
    }

    public static final class LoadResult {
        public final GameProject project;
        public final boolean recoveredFromBackup;
        public final boolean createdFresh;
        public final String warning;

        public LoadResult(GameProject project, boolean recoveredFromBackup, boolean createdFresh, String warning) {
            this.project = project;
            this.recoveredFromBackup = recoveredFromBackup;
            this.createdFresh = createdFresh;
            this.warning = warning;
        }
    }

    private GameProjectRepository() {
    }

    public static File getGameDir(String scId) {
        return new File(WorkspacePathManager.b(safeScId(scId)), "game");
    }

    public static File getGameProjectFile(String scId) {
        return new File(getGameDir(scId), "game_project.json");
    }

    public static File getBackupFile(File projectFile) {
        return new File(projectFile.getParentFile(), projectFile.getName() + ".bak");
    }

    public static LoadResult open(String scId) {
        try {
            return loadOrCreateFromFile(getGameProjectFile(scId), scId);
        } catch (RuntimeException e) {
            return unavailable();
        }
    }

    /** Only the main editor may initialize a new project or recover a backup. */
    public static synchronized GameProject readExisting(String scId) {
        try {
            return readDocument(getGameProjectFile(scId), scId);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static synchronized GameProject readBackup(String scId) {
        try {
            return readDocument(getBackupFile(getGameProjectFile(scId)), scId);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static GameProject readDocument(File file, String scId) throws IOException {
        // An inaccessible path is not evidence that the project is new.
        if (java.nio.file.Files.notExists(file.toPath())) return null;
        String json = readUtf8File(file);
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            if (!root.isJsonObject()) return null;
            com.google.gson.JsonElement version = root.getAsJsonObject().get("schemaVersion");
            if (version != null && version.getAsInt() > GameProject.CURRENT_SCHEMA_VERSION) {
                throw new IOException("Unsupported game schema");
            }
        } catch (com.google.gson.JsonParseException invalid) {
            return null;
        }
        return fromJsonOrNull(json, scId);
    }

    public static synchronized LoadResult loadOrCreateFromFile(File file, String scId) {
        String id = safeScId(scId);
        File backup = getBackupFile(file);
        try {
            GameProject primary = readDocument(file, id);
            if (primary != null) return new LoadResult(primary, false, false, null);

            GameProject recovered = readDocument(backup, id);
            if (recovered != null) {
                // Keep the damaged original for manual recovery. Never rotate it into .bak.
                if (file.exists()) {
                    File damaged = new File(file.getParentFile(), file.getName() + ".corrupt." + System.currentTimeMillis());
                    if (damaged.exists() || !file.renameTo(damaged)) return unavailable();
                }
                if (!writeUtf8FileAtomic(file, toJson(recovered), false)) return unavailable();
                return new LoadResult(recovered, true, false, "Recovered game_project.json from backup.");
            }
            if (file.exists() || backup.exists()) return unavailable();
            GameProject created = GameProject.createDefault(id);
            if (!saveToFile(file, id, created)) return unavailable();
            return new LoadResult(created, false, true, null);
        } catch (IOException | RuntimeException e) {
            return unavailable();
        }
    }

    private static LoadResult unavailable() {
        return new LoadResult(null, false, false, "Cannot safely open game_project.json.");
    }

    public static boolean saveSnapshot(String scId, String json) {
        if (safeScId(scId).isEmpty() || json == null) return false;
        try {
            return writeUtf8FileAtomic(getGameProjectFile(scId), json, true);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean save(String scId, GameProject project) {
        if (safeScId(scId).isEmpty()) return false;
        try {
            return saveToFile(getGameProjectFile(scId), scId, project);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static synchronized boolean saveToFile(File file, String scId, GameProject project) {
        if (project == null || file == null || project.schemaVersion > GameProject.CURRENT_SCHEMA_VERSION) {
            return false;
        }
        try {
            String id = safeScId(scId);
            project.ensureInitialized(id);
            project.scId = id;
            return writeUtf8FileAtomic(file, toJson(project), true);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String toJson(GameProject project) {
        if (project == null) {
            return "{}";
        }
        return GSON.toJson(project);
    }

    public static GameProject fromJsonOrNull(String json, String scId) {
        String safeId = safeScId(scId);
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            GameProject parsed = GSON.fromJson(json, GameProject.class);
            if (parsed == null || parsed.scenes == null || parsed.scenes.isEmpty() || parsed.scenes.contains(null)) {
                return null;
            }
            if (!safeId.isEmpty()) parsed.scId = safeId;
            parsed.ensureInitialized(safeId);
            return parsed;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static GameProject fromJson(String json, String scId) {
        GameProject parsed = fromJsonOrNull(json, scId);
        return parsed != null ? parsed : GameProject.createDefault(safeScId(scId));
    }

    public static ArrayList<String> getProjectImageNames(String scId) {
        return getProjectAssetNames(scId, AssetKind.IMAGE);
    }

    public static ArrayList<String> getProjectSoundNames(String scId) {
        return getProjectAssetNames(scId, AssetKind.SOUND);
    }

    public static ArrayList<String> getProjectFontNames(String scId) {
        return getProjectAssetNames(scId, AssetKind.FONT);
    }

    public static ArrayList<String> getProjectAssetNames(String scId, AssetKind kind) {
        String safeId = safeScId(scId);
        Set<String> names = new LinkedHashSet<>();
        try {
            ProjectResourceManager mgr = ProjectDataManagerRegistry.d(safeId);
            if (mgr != null) {
                List<String> managed = switch (kind) {
                    case IMAGE -> mgr.m();
                    case SOUND -> mgr.p();
                    case FONT -> mgr.k();
                };
                if (managed != null) {
                    for (String name : managed) {
                        addNormalizedName(names, name);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        collectDirectoryNames(getAssetDirectory(safeId, kind), names);
        return new ArrayList<>(names);
    }

    public static File getImageFile(String scId, String resName) {
        return getAssetFile(scId, resName, AssetKind.IMAGE);
    }

    public static File getSoundFile(String scId, String resName) {
        return getAssetFile(scId, resName, AssetKind.SOUND);
    }

    public static File getFontFile(String scId, String resName) {
        return getAssetFile(scId, resName, AssetKind.FONT);
    }

    public static File getAssetFile(String scId, String resName, AssetKind kind) {
        if (resName == null || resName.trim().isEmpty()) {
            return null;
        }
        String safeId = safeScId(scId);
        try {
            ProjectResourceManager mgr = ProjectDataManagerRegistry.d(safeId);
            if (mgr != null) {
                String path = switch (kind) {
                    case IMAGE -> mgr.f(resName);
                    case SOUND -> mgr.i(resName);
                    case FONT -> mgr.d(resName);
                };
                if (path != null && !path.isEmpty()) {
                    File f = new File(path);
                    if (f.exists() && f.isFile()) {
                        return f;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        File found = findResourceFileInDir(getAssetDirectory(safeId, kind), resName);
        if (found != null) {
            return found;
        }
        // Fallback to project assets/ directory for Preview <-> APK asset parity
        try {
            File assetsDir = new File(WorkspacePathManager.b(safeId), "files/assets");
            return findResourceFileInDir(assetsDir, resName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File getAssetDirectory(String safeId, AssetKind kind) {
        return switch (kind) {
            case IMAGE -> new File(WorkspacePathManager.g(), safeId);
            case SOUND -> new File(WorkspacePathManager.t(), safeId);
            case FONT -> new File(WorkspacePathManager.d(), safeId);
        };
    }

    private static String safeScId(String scId) {
        return scId == null ? "" : scId.trim();
    }

    private static void addNormalizedName(Set<String> out, String rawName) {
        if (rawName == null) {
            return;
        }
        String stripped = stripResourceExtension(rawName.trim());
        if (!stripped.isEmpty()) {
            out.add(stripped);
        }
    }

    private static void collectDirectoryNames(File dir, Set<String> out) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file != null && file.isFile() && !file.getName().startsWith(".")) {
                addNormalizedName(out, file.getName());
            }
        }
    }

    private static File findResourceFileInDir(File dir, String resName) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || resName == null) {
            return null;
        }
        String trimmed = resName.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        File direct = new File(dir, trimmed);
        if (direct.exists() && direct.isFile()) {
            return direct;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return null;
        }
        String targetBase = stripResourceExtension(trimmed).toLowerCase(Locale.ROOT);
        String targetSanitized = sanitizeResourceKey(targetBase);
        for (File file : files) {
            if (file == null || !file.isFile()) {
                continue;
            }
            String fileName = file.getName();
            if (fileName.equalsIgnoreCase(trimmed)) {
                return file;
            }
            String fileBase = stripResourceExtension(fileName).toLowerCase(Locale.ROOT);
            if (fileBase.equals(targetBase) || sanitizeResourceKey(fileBase).equals(targetSanitized)) {
                return file;
            }
        }
        return null;
    }

    private static String stripResourceExtension(String name) {
        if (name == null) {
            return "";
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".9.png")) {
            return name.substring(0, name.length() - 6);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            return name.substring(0, dot);
        }
        return name;
    }

    private static String sanitizeResourceKey(String base) {
        if (base == null) {
            return "";
        }
        return base.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }

    private static byte[] readBytes(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int read;
            while ((read = fis.read(buf)) != -1) {
                bos.write(buf, 0, read);
            }
            return bos.toByteArray();
        }
    }

    public static String readUtf8File(File file) throws IOException {
        return new String(readBytes(file), StandardCharsets.UTF_8);
    }

    public static synchronized boolean writeUtf8FileAtomic(File file, String content, boolean keepBackup) {
        if (file == null || content == null) return false;
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory())) return false;
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            if (file.exists()) {
                byte[] previous = readBytes(file);
                if (java.util.Arrays.equals(previous, bytes)) return true;
                if (keepBackup && previous.length > 0 && !replaceFile(getBackupFile(file), previous)) return false;
            }
            return replaceFile(file, bytes);
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    private static boolean replaceFile(File destination, byte[] bytes) throws IOException {
        File tmp = File.createTempFile("game-", ".tmp", destination.getAbsoluteFile().getParentFile());
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp)) {
                stream.write(bytes);
                stream.getFD().sync();
            }
            // Do not delete or truncate the last good document if replacement fails.
            try {
                java.nio.file.Files.move(tmp.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                return tmp.renameTo(destination);
            }
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }
}
