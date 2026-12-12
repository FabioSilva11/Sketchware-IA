package pro.sketchware.activities.game.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Root 2D game project configuration containing scenes, prefabs, and global variables.
 */
public class GameProject {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public int schemaVersion = CURRENT_SCHEMA_VERSION;
    public String scId;
    public int virtualWidth = 1280;
    public int virtualHeight = 720;
    public boolean landscape = true;
    public int targetFps = 60;
    public boolean showDebugHitboxes = false;
    public String startSceneId = "scene_1";
    public ArrayList<GameScene> scenes = new ArrayList<>();
    public ArrayList<GameObjectBean> prefabs = new ArrayList<>();
    public ArrayList<GameScriptNode> prefabScripts = new ArrayList<>();
    public HashMap<String, String> globalVariables = new HashMap<>();

    public GameProject() {
    }

    public void ensureInitialized(String fallbackScId) {
        if (schemaVersion <= 0) {
            schemaVersion = CURRENT_SCHEMA_VERSION;
        }
        if (scId == null || scId.isEmpty()) {
            scId = fallbackScId == null ? "" : fallbackScId;
        }
        if (virtualWidth <= 0) {
            virtualWidth = landscape ? 1280 : 720;
        }
        if (virtualHeight <= 0) {
            virtualHeight = landscape ? 720 : 1280;
        }
        if (targetFps <= 0) {
            targetFps = 60;
        }
        if (scenes == null) {
            scenes = new ArrayList<>();
        }
        if (scenes.isEmpty()) {
            GameProject def = createDefault(scId);
            scenes.addAll(def.scenes);
            if (prefabs == null || prefabs.isEmpty()) {
                prefabs = def.prefabs;
            }
            if (globalVariables == null || globalVariables.isEmpty()) {
                globalVariables = def.globalVariables;
            }
            startSceneId = def.startSceneId;
        }
        for (GameScene scene : scenes) {
            if (scene != null) {
                scene.ensureInitialized();
            }
        }
        if (prefabs == null) {
            prefabs = new ArrayList<>();
        } else {
            for (GameObjectBean prefab : prefabs) {
                if (prefab != null) {
                    prefab.ensureInitialized();
                }
            }
        }
        if (prefabScripts == null) {
            prefabScripts = new ArrayList<>();
        } else {
            for (GameScriptNode script : prefabScripts) {
                if (script != null) {
                    script.ensureInitialized();
                }
            }
        }
        if (globalVariables == null) {
            globalVariables = new HashMap<>();
        }
        if (startSceneId == null || startSceneId.isEmpty() || getSceneById(startSceneId) == null) {
            startSceneId = scenes.get(0).id;
        }
    }

    /**
     * Removes a saved prefab by ID and cascades deletion to matching {@link #prefabScripts}.
     *
     * @return {@code true} if a prefab was removed.
     */
    public boolean removePrefab(String prefabId) {
        if (prefabId == null || prefabId.isEmpty() || prefabs == null) {
            return false;
        }
        boolean removed = false;
        for (int i = prefabs.size() - 1; i >= 0; i--) {
            GameObjectBean p = prefabs.get(i);
            if (p != null && prefabId.equals(p.id)) {
                prefabs.remove(i);
                removed = true;
            }
        }
        if (prefabScripts != null) {
            for (int i = prefabScripts.size() - 1; i >= 0; i--) {
                GameScriptNode s = prefabScripts.get(i);
                if (s != null && prefabId.equals(s.targetObjectId)) {
                    prefabScripts.remove(i);
                }
            }
        }
        return removed;
    }

    public boolean prefabInUse(GameObjectBean prefab) {
        for (GameScene scene : scenes) {
            if (usesPrefab(scene.objects, scene.scripts, prefab)) return true;
        }
        return usesPrefab(prefabs, prefabScripts, prefab);
    }

    private static boolean usesPrefab(List<GameObjectBean> objects, List<GameScriptNode> scripts,
                                      GameObjectBean prefab) {
        for (GameObjectBean obj : objects) {
            if (obj != null && obj != prefab && (prefab.id.equals(obj.prefabId)
                    || prefab.name.equalsIgnoreCase(obj.prefabName))) return true;
        }
        for (GameScriptNode script : scripts) {
            if (script == null || prefab.id.equals(script.targetObjectId)) continue;
            if (spawnsPrefab(script.blocks, prefab)) return true;
            for (List<GameBlockItem> stack : script.floatingStacks) {
                if (spawnsPrefab(stack, prefab)) return true;
            }
        }
        return false;
    }

    private static boolean spawnsPrefab(List<GameBlockItem> items, GameObjectBean prefab) {
        if (items == null) return false;
        for (GameBlockItem b : items) {
            if (b == null) continue;
            if ("spawnPrefab".equals(b.opCode) && !b.parameters.isEmpty() && b.getParamBlock(0) == null) {
                String target = b.parameters.get(0);
                if (prefab.id.equals(target) || prefab.name.equalsIgnoreCase(target)) return true;
            }
            if (spawnsPrefab(b.subStack1, prefab) || spawnsPrefab(b.subStack2, prefab)
                    || spawnsPrefab(b.paramBlocks, prefab)) return true;
        }
        return false;
    }

    /** Legacy callers use the start scene for blocks and the next level for goals. */
    public void cleanupDeletedSceneReferences(String id, String name) {
        GameScene fallback = getStartScene();
        if (getSceneById(startSceneId) == null) startSceneId = fallback == null ? "" : fallback.id;
        visitLinks(id, name, null, "__next__", fallback == null ? "" : fallback.id,
                fallback == null ? "" : fallback.name);
    }

    public int countIncomingLinks(GameScene scene) {
        return visitLinks(scene.id, scene.name, scene, null, null, null);
    }

    public boolean deleteScene(GameScene scene, GameScene replacement) {
        if (scene == null || replacement == null || scene == replacement
                || !scenes.contains(scene) || !scenes.contains(replacement)) return false;
        visitLinks(scene.id, scene.name, scene, replacement.id, replacement.id, replacement.id);
        if (scene.id.equals(startSceneId)) startSceneId = replacement.id;
        return scenes.remove(scene);
    }

    public GameScene getSceneById(String id) {
        if (id == null || scenes == null) {
            return null;
        }
        for (GameScene scene : scenes) {
            if (scene != null && id.equals(scene.id)) {
                return scene;
            }
        }
        return null;
    }

    /** Keep ID-based links stable even when another level is given the same display label. */
    public GameScene resolveScene(String reference) {
        if (reference == null || reference.trim().isEmpty()) return null;
        String key = reference.trim();
        GameScene direct = getSceneById(key);
        if (direct != null) return direct;
        GameScene match = null;
        for (GameScene candidate : scenes) {
            if (candidate == null || !key.equalsIgnoreCase(candidate.name)) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match;
    }

    /** Convert only literal destinations. Work on a copy when preparing display labels. */
    public void mapScriptDestinations(GameScriptNode node, boolean display) {
        if (node == null) return;
        mapDestinations(node.blocks, display);
        if (node.floatingStacks != null) {
            for (List<GameBlockItem> stack : node.floatingStacks) mapDestinations(stack, display);
        }
    }

    private void mapDestinations(List<GameBlockItem> blocks, boolean display) {
        if (blocks == null) return;
        for (GameBlockItem block : blocks) {
            if (block == null) continue;
            if (isSceneLiteral(block)) {
                GameScene destination = resolveScene(block.parameters.get(0));
                if (destination != null) {
                    boolean unambiguous = resolveScene(destination.name) == destination;
                    block.parameters.set(0, display && unambiguous ? destination.name : destination.id);
                }
            }
            mapDestinations(block.paramBlocks, display);
            mapDestinations(block.subStack1, display);
            mapDestinations(block.subStack2, display);
        }
    }

    public static boolean isSceneLiteral(GameBlockItem block) {
        return ("loadScene".equals(block.opCode) || "loadSceneWithTransition".equals(block.opCode))
                && block.parameters != null && !block.parameters.isEmpty() && block.getParamBlock(0) == null;
    }

    public GameScene getStartScene() {
        GameScene start = getSceneById(startSceneId);
        if (start != null) {
            return start;
        }
        if (scenes != null && !scenes.isEmpty()) {
            return scenes.get(0);
        }
        return null;
    }

    /**
     * Checks whether any scene (excluding {@code excludeSceneId} if provided) already uses {@code name}.
     */
    public boolean hasSceneWithName(String name, String excludeSceneId) {
        if (name == null || scenes == null) {
            return false;
        }
        String candidate = name.trim();
        if (candidate.isEmpty()) {
            return false;
        }
        for (GameScene scene : scenes) {
            if (scene == null || scene.name == null) {
                continue;
            }
            if (excludeSceneId != null && excludeSceneId.equals(scene.id)) {
                continue;
            }
            if (candidate.equalsIgnoreCase(scene.name.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renames {@code targetScene} after validating non-empty unique name, and propagates the name
     * change to all Goal targets and scene-loading blocks across the project.
     *
     * @return {@code true} if the scene name is valid and applied (or unchanged); {@code false} if invalid or duplicate.
     */
    public boolean renameScene(GameScene targetScene, String rawNewName) {
        if (targetScene == null || rawNewName == null) {
            return false;
        }
        String newName = rawNewName.trim();
        if (newName.isEmpty()) {
            return false;
        }
        String oldName = targetScene.name == null ? "" : targetScene.name.trim();
        if (newName.equals(oldName)) {
            targetScene.name = newName;
            return true;
        }
        if (hasSceneWithName(newName, targetScene.id)) {
            return false;
        }
        targetScene.name = newName;
        if (!oldName.isEmpty()) {
            propagateSceneNameChange(oldName, newName);
        }
        return true;
    }

    private void propagateSceneNameChange(String oldName, String newName) {
        visitLinks(null, oldName, null, newName, null, newName);
    }

    // A null replacement means count only. Never rewrite arbitrary text or computed arguments.
    private int visitLinks(String id, String name, GameScene excluded, String goal,
                           String idReplacement, String nameReplacement) {
        SceneLinks links = new SceneLinks(id, name, goal, idReplacement, nameReplacement);
        if (scenes != null) {
            for (GameScene scene : scenes) {
                if (scene != null && scene != excluded) links.visit(scene.objects, scene.scripts);
            }
        }
        links.visit(prefabs, prefabScripts);
        return links.count;
    }

    private static final class SceneLinks {
        final String id, name, goal, idReplacement, nameReplacement;
        int count;

        SceneLinks(String id, String name, String goal, String idReplacement, String nameReplacement) {
            this.id = id;
            this.name = name;
            this.goal = goal;
            this.idReplacement = idReplacement;
            this.nameReplacement = nameReplacement;
        }

        private String resolve(String value, boolean object) {
            if (value == null || value.trim().isEmpty()) return value;
            String ref = value.trim();
            boolean byId = ref.equals(id);
            if (!byId && !ref.equalsIgnoreCase(name)) return value;
            if (object && ("__next__".equals(ref) || "__prev__".equals(ref))) return value;
            count++;
            String replacement = object ? goal : (byId ? idReplacement : nameReplacement);
            return replacement == null ? value : replacement;
        }

        void visit(List<GameObjectBean> objects, List<GameScriptNode> scripts) {
            if (objects != null) {
                for (GameObjectBean obj : objects) {
                    if (obj != null) obj.targetScene = resolve(obj.targetScene, true);
                }
            }
            if (scripts == null) return;
            for (GameScriptNode node : scripts) {
                if (node == null) continue;
                blocks(node.blocks);
                if (node.floatingStacks != null) {
                    for (List<GameBlockItem> stack : node.floatingStacks) blocks(stack);
                }
            }
        }

        void blocks(List<GameBlockItem> items) {
            if (items == null) return;
            for (GameBlockItem b : items) {
                if (b == null) continue;
                if (isSceneLiteral(b)) {
                    b.parameters.set(0, resolve(b.parameters.get(0), false));
                }
                blocks(b.paramBlocks);
                blocks(b.subStack1);
                blocks(b.subStack2);
            }
        }
    }

    /**
     * Creates an empty starter 2D game project with a blank "Scene 1"
     * so the user can freely choose and place any world/HUD objects.
     */
    public static GameProject createDefault(String scId) {
        GameProject project = new GameProject();
        project.scId = scId == null ? "" : scId;
        project.virtualWidth = 1280;
        project.virtualHeight = 720;
        project.landscape = true;
        project.targetFps = 60;
        project.showDebugHitboxes = false;
        project.startSceneId = "scene_1";

        GameScene scene = new GameScene("scene_1", "Scene 1");
        scene.backgroundColor = 0xFF141A24;
        scene.gravityY = 980f;
        scene.worldWidth = 0;
        scene.worldHeight = 0;
        scene.worldBoundsMode = GameScene.WORLD_BOUNDS_FREE;

        project.scenes.add(scene);
        return project;
    }
}
