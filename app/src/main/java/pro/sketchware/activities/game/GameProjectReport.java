package pro.sketchware.activities.game;

import android.content.Context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import pro.sketchware.R;
import pro.sketchware.activities.game.blocks.GameBlockCatalog;
import pro.sketchware.activities.game.model.GameBlockItem;
import pro.sketchware.activities.game.model.GameObjectBean;
import pro.sketchware.activities.game.model.GameProject;
import pro.sketchware.activities.game.model.GameProjectRepository;
import pro.sketchware.activities.game.model.GameProjectRepository.AssetKind;
import pro.sketchware.activities.game.model.GameScene;
import pro.sketchware.activities.game.model.GameScriptNode;

/** Scan a detached revision. Runtime expressions cannot be resolved by the editor. */
final class GameProjectReport {
    record Entry(String label, String sceneId, String objectId, String eventId) {}

    final List<Entry> issues = new ArrayList<>();
    final List<Entry> resources = new ArrayList<>();
    private final HashMap<String, Boolean> available = new HashMap<>();
    private final GameProject project;
    private final Context context;
    private String sceneId, objectId, eventId;

    GameProjectReport(Context context, GameProject project) {
        this.context = context;
        this.project = project;
        for (GameScene scene : project.scenes) {
            sceneId = scene.id;
            objectId = eventId = null;
            asset(scene.name, scene.backgroundSprite, AssetKind.IMAGE);
            asset(scene.name, scene.bgmSound, AssetKind.SOUND);
            scan(scene.name, scene.objects, scene.scripts);
        }
        sceneId = null;
        scan(context.getString(R.string.game_editor_prefabs), project.prefabs, project.prefabScripts);
    }

    private void scan(String group, List<GameObjectBean> objects, List<GameScriptNode> scripts) {
        HashMap<String, String> names = new HashMap<>();
        eventId = null;
        for (GameObjectBean object : objects) {
            if (object == null) continue;
            objectId = object.id;
            names.put(object.id, object.name);
            String path = group + " › " + object.name;
            asset(path, object.spriteResName, AssetKind.IMAGE);
            asset(path, object.soundResName, AssetKind.SOUND);
            asset(path, object.fontResName, AssetKind.FONT);
            frames(path, object.spriteFrames);
            String goal = object.targetScene;
            if (GameObjectBean.TYPE_GOAL.equals(object.type) && goal != null && !goal.isEmpty()
                    && !"__prev__".equals(goal) && !"__next__".equals(goal) && project.resolveScene(goal) == null) {
                missing(path, goal);
            }
        }
        for (GameScriptNode node : scripts) {
            if (node == null) continue;
            eventId = node.id;
            objectId = GameScriptNode.SCENE_TARGET_ID.equals(node.targetObjectId) ? null : node.targetObjectId;
            String path = group;
            if (objectId != null) path += " › " + names.getOrDefault(objectId, objectId);
            path += " › " + node.eventType;
            if (node.eventParam != null && !node.eventParam.isEmpty()) path += " (" + node.eventParam + ")";
            if (objectId != null && !names.containsKey(objectId)) missing(path, objectId);
            blocks(path, node.blocks);
            for (List<GameBlockItem> stack : node.floatingStacks) {
                blocks(path + " › " + context.getString(R.string.game_editor_detached), stack);
            }
        }
    }

    private void blocks(String path, List<GameBlockItem> blocks) {
        if (blocks == null) return;
        for (GameBlockItem b : blocks) {
            if (b == null) continue;
            String at = path + " › " + b.opCode;
            if (GameBlockCatalog.findByOpCode(b.opCode) == null) {
                issues.add(entry(at + " · " + context.getString(R.string.game_editor_unknown)));
            }
            if (!b.parameters.isEmpty()) {
                int slot = "setSprite".equals(b.opCode) && b.parameters.size() > 1 ? 1 : 0;
                String value = b.parameters.get(slot);
                if (b.getParamBlock(slot) == null && value != null && !value.contains("{")) {
                    switch (b.opCode) {
                        case "setSprite", "setBackdrop" -> asset(at, value, AssetKind.IMAGE);
                        case "playBgm", "playSound" -> asset(at, value, AssetKind.SOUND);
                        case "setAnimFrames" -> frames(at, value);
                        case "loadScene", "loadSceneWithTransition" -> {
                            if (project.resolveScene(value) == null) missing(at, value);
                        }
                    }
                }
            }
            blocks(at, b.paramBlocks);
            blocks(at, b.subStack1);
            blocks(at, b.subStack2);
        }
    }

    private void frames(String path, String frames) {
        if (frames == null || frames.isEmpty()) return;
        for (String frame : frames.split(",")) asset(path, frame, AssetKind.IMAGE);
    }

    private void asset(String path, String name, AssetKind kind) {
        if (name == null || name.trim().isEmpty()) return;
        String key = kind.name() + " · " + name.trim();
        resources.add(entry(path + "\n" + key));
        if (!available.computeIfAbsent(key, ignored ->
                GameProjectRepository.getAssetFile(project.scId, name.trim(), kind) != null)) {
            missing(path, key);
        }
    }

    private void missing(String path, String value) {
        issues.add(entry(path + "\n" + context.getString(R.string.game_editor_missing) + " · " + value));
    }

    private Entry entry(String label) {
        return new Entry(label, sceneId, objectId, eventId);
    }
}
