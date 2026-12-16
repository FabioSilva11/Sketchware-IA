package pro.sketchware.workspace;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Set;

import pro.sketchware.activities.game3d.Game3DNewProject;
import pro.sketchware.core.MapJsonCodec;
import pro.sketchware.core.MapValueUtils;
import pro.sketchware.core.PreferenceStore;
import pro.sketchware.filemanagers.FileCryptoUtils;

public class RecentProjectsRegistry {
    public static final String PROJECT_KIND_KEY = "project_kind";
    public static final String PROJECT_KIND_SKETCHWARE = "sketchware";
    public static final String PROJECT_KIND_ANDROID_STUDIO = "android_studio";
    public static final String PROJECT_KIND_GAME_2D = "game_2d";
    public static final String PROJECT_KIND_GAME_3D = "game_3d";
    // Lazily shared store handle, touched from several threads (activities, data reset).
    public static volatile PreferenceStore a;

    public static ArrayList<HashMap<String, Object>> a() {
        ArrayList<HashMap<String, Object>> arrayList = new ArrayList<>();
        File[] directories = new File(WorkspacePathManager.n()).listFiles();
        if (directories != null) {
            for (File directory : directories) {
                HashMap<String, Object> metadata = readProjectMetadata(directory, directory.getName());
                if (metadata != null) {
                    arrayList.add(metadata);
                }
            }
        }
        return arrayList;
    }

    public static HashMap<String, Object> a(String str) {
        for (HashMap<String, Object> stringObjectHashMap : a()) {
            if (MapValueUtils.c(stringObjectHashMap, "my_sc_pkg_name").equals(str) && MapValueUtils.b(stringObjectHashMap, "proj_type") == 1) {
                return stringObjectHashMap;
            }
        }
        return null;
    }

    public static synchronized void deleteProject(Context context, String id, boolean androidStudio)
            throws IOException {
        if (id == null || id.trim().isEmpty() || id.equals(".") || id.equals("..")
                || id.indexOf('/') >= 0 || id.indexOf('\\') >= 0) {
            throw new IOException("Invalid project ID");
        }

        ArrayList<Path> paths = new ArrayList<>();
        if (!androidStudio) {
            paths.add(Paths.get(WorkspacePathManager.d(id)));
            paths.add(Paths.get(WorkspacePathManager.a(id)));
        }
        paths.add(Paths.get(WorkspacePathManager.b(id)));
        paths.add(Paths.get(WorkspacePathManager.g(), id));
        paths.add(Paths.get(WorkspacePathManager.t(), id));
        paths.add(Paths.get(WorkspacePathManager.d(), id));
        paths.add(Paths.get(WorkspacePathManager.e(), id));
        // The registry entry stays visible until all auxiliary data has been staged.
        Path projectDirectory = Paths.get(WorkspacePathManager.c(id));
        paths.add(projectDirectory);
        Path staged = ProjectDirectoryDeletion.stage(projectDirectory.getParent().getParent(), paths);

        try {
            ProjectDirectoryDeletion.purge(staged);
        } catch (IOException | RuntimeException cleanupFailure) {
            // The staged files no longer belong to any active project ID.
            Log.w("ProjectDeletion", "Failed to clean up staged project files", cleanupFailure);
        }

        if (!androidStudio) {
            for (String prefix : new String[]{"D01_", "D02_", "D03_", "D04_"}) {
                try {
                    new PreferenceStore(context, prefix + id).a();
                } catch (RuntimeException cleanupFailure) {
                    Log.w("ProjectDeletion", "Failed to clear deleted-project preferences", cleanupFailure);
                }
            }
        }
    }

    public static void a(Context context, boolean z) {
        if (a == null) {
            synchronized (RecentProjectsRegistry.class) {
                if (a == null) {
                    a = new PreferenceStore(context, "P15");
                }
            }
        }
    }

    public static void a(String str, HashMap<String, Object> hashMap) {
        if (MapValueUtils.c(hashMap, PROJECT_KIND_KEY).isEmpty()) {
            hashMap.put(PROJECT_KIND_KEY, PROJECT_KIND_SKETCHWARE);
        }
        saveProjectMetadata(WorkspacePathManager.c(str), hashMap);
    }

    /** Strict creation for 3D only: do not use the legacy best-effort metadata writer. */
    public static void createGame3DProject(String id, HashMap<String, Object> data, String sceneName)
            throws IOException {
        if (id == null || !id.matches("[0-9]{1,18}") || !id.equals(MapValueUtils.c(data, "sc_id"))
                || !PROJECT_KIND_GAME_3D.equals(MapValueUtils.c(data, PROJECT_KIND_KEY))) {
            throw new IOException("Identificador ou tipo do projeto 3D inválido.");
        }
        byte[] bytes = new FileCryptoUtils().d(MapJsonCodec.a(data));
        Game3DNewProject.initialize(new File(WorkspacePathManager.b(id)).toPath(), sceneName,
                new File(WorkspacePathManager.c(id), "project").toPath(), bytes);
    }

    public static void registerNewProject(String id, HashMap<String, Object> data) throws IOException {
        writeNewProjectRegistration(new File(WorkspacePathManager.c(id)).toPath(), data);
    }

    public static void writeNewProjectRegistration(Path directory, HashMap<String, Object> data) throws IOException {
        NewProjectRegistration.publish(directory.resolve("project"),
                new FileCryptoUtils().d(MapJsonCodec.a(data)));
    }

    public static void saveAndroidStudioProject(String str, HashMap<String, Object> hashMap) {
        hashMap.put(PROJECT_KIND_KEY, PROJECT_KIND_ANDROID_STUDIO);
        hashMap.put("proj_type", 2);
        hashMap.put("studio_path", WorkspacePathManager.getAndroidStudioProjectPath(str));
        saveProjectMetadata(WorkspacePathManager.getAndroidStudioProjectPath(str), hashMap);
    }

    private static void saveProjectMetadata(String projectDirectory, HashMap<String, Object> hashMap) {
        File file = new File(projectDirectory);
        if (!file.exists()) {
            file.mkdirs();
        }
        String projectMetadataPath = projectDirectory + File.separator + "project";
        String a = MapJsonCodec.a(hashMap);
        FileCryptoUtils oBVar = new FileCryptoUtils();
        try {
            oBVar.a(projectMetadataPath, oBVar.d(a));
        } catch (Throwable e) {
            Log.e("ERROR", e.getMessage(), e);
        }
    }

    public static String b() {
        int parseInt = Integer.parseInt("600") + 1;
        Set<String> reservedProjectIds = new HashSet<>();
        collectProjectDirectoryNames(reservedProjectIds, new File(WorkspacePathManager.n()));
        // A project removed outside Sketchware can leave data/<id> or mysc/<id> behind; reusing that id would hand

        // the new project the old project's generated code and build output.

        collectProjectDirectoryNames(reservedProjectIds, new File(WorkspacePathManager.getAbsolutePathOf(WorkspacePathManager.d)));
        collectProjectDirectoryNames(reservedProjectIds, new File(WorkspacePathManager.getAbsolutePathOf(WorkspacePathManager.b)));
        for (HashMap<String, Object> stringObjectHashMap : a()) {
            try {
                String projectId = MapValueUtils.c(stringObjectHashMap, "sc_id");
                reservedProjectIds.add(projectId);
                parseInt = Math.max(parseInt, Integer.parseInt(projectId) + 1);
            } catch (Exception ignored) {
            }
        }
        for (String projectId : reservedProjectIds) {
            try {
                parseInt = Math.max(parseInt, Integer.parseInt(projectId) + 1);
            } catch (Exception ignored) {
            }
        }
        while (reservedProjectIds.contains(String.valueOf(parseInt))) {
            parseInt++;
        }
        return String.valueOf(parseInt);
    }

    private static void collectProjectDirectoryNames(Set<String> projectIds, File root) {
        File[] listFiles = root.listFiles();
        if (listFiles == null) {
            return;
        }
        for (File file : listFiles) {
            if (file.exists()) {
                projectIds.add(file.getName());
            }
        }
    }

    public static HashMap<String, Object> b(String str) {
        return readProjectMetadata(new File(WorkspacePathManager.c(str)), str);
    }

    private static HashMap<String, Object> readProjectMetadata(File projectDirectory, String expectedId) {
        Throwable e;
        FileCryptoUtils oBVar = new FileCryptoUtils();
        HashMap<String, Object> hashMap = null;
        try {
            if (!new File(projectDirectory, "project").isFile()) {
                return null;
            }
            String path = projectDirectory.getAbsolutePath() + File.separator + "project";
            HashMap<String, Object> a = MapJsonCodec.a(oBVar.a(oBVar.h(path)));
            try {
                if (!MapValueUtils.c(a, "sc_id").equals(expectedId)) {
                    return null;
                }
                if (MapValueUtils.c(a, PROJECT_KIND_KEY).isEmpty()) {
                    a.put(PROJECT_KIND_KEY, PROJECT_KIND_SKETCHWARE);
                }
                if (isAndroidStudioProject(a)) {
                    a.put(PROJECT_KIND_KEY, PROJECT_KIND_ANDROID_STUDIO);
                    a.put("proj_type", 2);
                    a.put("studio_path", projectDirectory.getAbsolutePath());
                }
                return a;
            } catch (Exception e2) {
                e = e2;
                hashMap = a;
                Log.e("ERROR", e.getMessage(), e);
                return hashMap;
            }
        } catch (Exception e3) {
            e = e3;
            Log.e("ERROR", e.getMessage(), e);
            return hashMap;
        }
    }

    public static void b(String str, HashMap<String, Object> hashMap) {
        File file = new File(WorkspacePathManager.c(str));
        if (file.exists()) {
            String path = file + File.separator + "project";
            FileCryptoUtils fileUtil = new FileCryptoUtils();
            try {
                HashMap<String, Object> a = MapJsonCodec.a(fileUtil.a(fileUtil.h(path)));
                if (MapValueUtils.c(a, "sc_id").equals(str)) {
                    if (hashMap.containsKey("isIconAdaptive")) {
                        a.put("isIconAdaptive", hashMap.get("isIconAdaptive"));
                    }
                    if (hashMap.containsKey("custom_icon")) {
                        a.put("custom_icon", hashMap.get("custom_icon"));
                    }
                    a.put("my_sc_pkg_name", hashMap.get("my_sc_pkg_name"));
                    a.put("my_ws_name", hashMap.get("my_ws_name"));
                    a.put("my_app_name", hashMap.get("my_app_name"));
                    a.put("sc_ver_code", hashMap.get("sc_ver_code"));
                    a.put("sc_ver_name", hashMap.get("sc_ver_name"));
                    a.put("sketchware_ver", hashMap.get("sketchware_ver"));
                    a.put("color_accent", hashMap.get("color_accent"));
                    a.put("color_primary", hashMap.get("color_primary"));
                    a.put("color_primary_dark", hashMap.get("color_primary_dark"));
                    a.put("color_control_highlight", hashMap.get("color_control_highlight"));
                    a.put("color_control_normal", hashMap.get("color_control_normal"));
                    if (hashMap.containsKey(PROJECT_KIND_KEY)) {
                        a.put(PROJECT_KIND_KEY, hashMap.get(PROJECT_KIND_KEY));
                    }
                    if (hashMap.containsKey("proj_type")) {
                        a.put("proj_type", hashMap.get("proj_type"));
                    }
                    if (hashMap.containsKey("studio_path")) {
                        a.put("studio_path", hashMap.get("studio_path"));
                    }
                    fileUtil.a(path, fileUtil.d(MapJsonCodec.a(a)));
                }
            } catch (Throwable e) {
                Log.e("DEBUG", e.getMessage(), e);
            }
        }
    }

    public static boolean isAndroidStudioProject(HashMap<String, Object> projectMap) {
        return PROJECT_KIND_ANDROID_STUDIO.equals(MapValueUtils.c(projectMap, PROJECT_KIND_KEY)) || MapValueUtils.b(projectMap, "proj_type") == 2;
    }

    public static boolean isGame3DProject(HashMap<String, Object> projectMap) {
        return PROJECT_KIND_GAME_3D.equals(MapValueUtils.c(projectMap, PROJECT_KIND_KEY));
    }

    public static boolean isGameProject(HashMap<String, Object> projectMap) {
        return PROJECT_KIND_GAME_2D.equals(MapValueUtils.c(projectMap, PROJECT_KIND_KEY));
    }

    public static String c() {
        ArrayList<HashMap<String, Object>> var0 = a();
        ArrayList<Integer> projectIndices = new ArrayList<>();

        for (HashMap<String, Object> stringObjectHashMap : var0) {
            String workspaceName = MapValueUtils.c(stringObjectHashMap, "my_ws_name");
            if (workspaceName.equals("NewProject")) {
                projectIndices.add(1);
            } else if (workspaceName.indexOf("NewProject") == 0) {
                try {
                    projectIndices.add(Integer.parseInt(workspaceName.substring(10)));
                } catch (Exception ignored) {
                }
            }
        }

        projectIndices.sort(new IntegerComparator());
        int var3 = 0;

        for (int nextProjectIndex : projectIndices) {
            int var5 = var3 + 1;
            if (nextProjectIndex == var5) {
                var3 = var5;
            } else {
                if (nextProjectIndex == var3) {
                    continue;
                }
                break;
            }
        }

        if (var3 == 0) {
            return "NewProject";
        } else {
            return "NewProject" + (var3 + 1);
        }
    }

    public static void d() {
        for (String str : (Set<String>)a.c().keySet()) {
            a(str, a.g(str));
        }
        a.a();
    }

    private static class IntegerComparator implements Comparator<Integer> {

        @Override
        public int compare(Integer first, Integer second) {
            return first.compareTo(second);
        }
    }
}
