package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Creates a real exported project and its runtime test. Args: existing output dir, main assets dir.
 * Unzip multi-camera.zip, copy multi_camera_runtime.gd into it and run with
 * godot --headless --path <unzipped-dir> -s res://multi_camera_runtime.gd.
 */
public final class Game3DMultiCameraCrossLayerSmoke {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]), assets = Path.of(args[1]);
        Path vault = Files.createDirectory(output.resolve("multi-camera-assets"));
        var doc = new Game3DNativeDocument();
        check(doc.load(json("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """)), "open empty v4 scene");
        check(doc.insert("camera", 0, 0, 0) == 1, "insert initial camera");
        check(doc.insert("camera", 0, 0, 0) == 2, "insert second camera");
        check(doc.insert("cube", 1, 0, 0) == 3, "insert target");
        check(doc.insertHudText(100, 100) == 4, "insert HUD for negative case");
        check(doc.transform(1, new double[]{4, 5, 6}, new double[]{-20, 30, 0}, new double[]{1, 1, 1}),
                "initial pose");
        check(doc.transform(2, new double[]{6, 7, 8}, new double[]{-30, 40, 0}, new double[]{1, 1, 1}),
                "second pose");
        check(doc.setCameraPreview(1, true), "select initial camera");
        check(doc.updateObject(2, json("{\"active\":true}")), "enable second camera");
        check(!doc.updateObject(1, json("{\"parent_id\":3}"))
                && !doc.updateObject(3, json("{\"parent_id\":1}")), "cameras stay root and leaf");

        JsonObject program = json("""
            {
              "button_press":[{"op":"set_active_camera","args":[2]},{"op":"set_camera_target","args":[2,3]}],
              "trigger_enter":[{"op":"set_xyz","args":[3,{"op":"number","args":[9]},{"op":"number","args":[0]},{"op":"number","args":[0]}]}],
              "trigger_exit":[{"op":"clear_camera_target","args":[2]}]
            }
            """);
        check(doc.setProgram(program), "install explicit runtime camera blocks");
        var snapshot = doc.snapshot();
        for (String invalid : new String[]{
                "{\"op\":\"set_active_camera\",\"args\":[3]}",
                "{\"op\":\"set_active_camera\",\"args\":[999]}",
                "{\"op\":\"set_active_camera\",\"args\":[\"2\"]}",
                "{\"op\":\"set_camera_target\",\"args\":[2,1]}",
                "{\"op\":\"set_camera_target\",\"args\":[2,4]}",
                "{\"op\":\"clear_camera_target\",\"args\":[3]}"}) {
            check(!doc.setProgram(json("{\"start\":[" + invalid + "]}")) && doc.snapshot().equals(snapshot),
                    "invalid block rejected atomically: " + invalid);
        }
        check(!doc.delete(2) && !doc.delete(3) && doc.snapshot().equals(snapshot),
                "referenced camera/target deletion rejected without graph damage");
        var duplicateInitial = snapshot.deepCopy();
        duplicateInitial.getAsJsonArray("objects").get(1).getAsJsonObject().addProperty("camera_preview", true);
        check(!new Game3DNativeDocument().load(duplicateInitial), "malformed dual initial cameras rejected");
        var scenePath = output.resolve("multi-camera-native.json");
        check(doc.save(scenePath), "save document");
        var reopened = new Game3DNativeDocument();
        check(reopened.open(scenePath) && reopened.snapshot().equals(snapshot), "native save/reopen exact");

        var project = new Game3DSceneCollection();
        check(project.fromSingle("Duas câmeras", reopened), "make collection");
        Path zip = output.resolve("multi-camera.zip");
        GodotSceneCollectionArchive.write(zip, project, name -> Files.newInputStream(assets.resolve(name)), vault, vault);
        try (var archive = new ZipFile(zip.toFile());
             var reader = new java.io.InputStreamReader(
                     archive.getInputStream(archive.getEntry(GodotSceneCollectionArchive.COLLECTION_ENTRY)),
                     java.nio.charset.StandardCharsets.UTF_8)) {
            check(JsonParser.parseReader(reader).equals(project.snapshot()), "ZIP preserves exact authored camera state");
        }
        Files.writeString(output.resolve("multi_camera_runtime.gd"), RUNTIME);
        System.out.println("PASS: native multi-camera validation, atomic edit/deletion checks and real ZIP.");
    }

    private static JsonObject json(String source) {
        return JsonParser.parseString(source).getAsJsonObject();
    }
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    private static final String RUNTIME = """
            extends SceneTree

            func _initialize() -> void:
                call_deferred("_verify")

            func _verify() -> void:
                var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
                var host := entry.instantiate()
                root.add_child(host)
                await process_frame
                var runner := host.get_node("SceneRunner")
                if not runner.switch_scene(1) or runner.runtime == null:
                    return _fail("exported camera scene did not load")
                var runtime = runner.runtime
                var original := runtime._state.duplicate(true) as Dictionary
                if not _pose(Vector3(4, 5, 6), Vector3(-20, 30, 0)):
                    return _fail("initial viewport pose is not camera 1")
                if not runtime._run_scene_event("button_press"):
                    return _fail("switch/follow event failed")
                await process_frame
                if not _pose(Vector3(6, 7, 8), Vector3(-30, 40, 0)):
                    return _fail("switch did not honor the second pose and preserve offset")
                if not runtime._run_scene_event("trigger_enter"):
                    return _fail("move target event failed")
                for frame in range(8):
                    await physics_frame
                if not _pose(Vector3(14, 7, 8), Vector3(-30, 40, 0)):
                    return _fail("active camera did not maintain world-space offset/rotation")
                if not runtime._run_scene_event("trigger_exit"):
                    return _fail("clear target event failed")
                runtime.renderer.get_node(3).position = Vector3(19, 0, 0)
                for frame in range(8):
                    await physics_frame
                var current := root.get_camera_3d()
                if current == null or current.global_position.x > 14.01:
                    return _fail("camera still followed the old target after detach")
                if runtime._state != original:
                    return _fail("runtime modified the authored graph")
                runtime.actor.restart()
                await process_frame
                if not _pose(Vector3(4, 5, 6), Vector3(-20, 30, 0)):
                    return _fail("runtime restart failed to restore the initial camera")
                print("PASS: exported initial camera, event switch, follow offset/rotation, detach and restart.")
                quit(0)

            func _pose(position: Vector3, rotation: Vector3) -> bool:
                var camera := root.get_camera_3d()
                return is_instance_valid(camera) and camera.global_position.is_equal_approx(position) \\
                    and camera.global_basis.is_equal_approx(Basis.from_euler(rotation * PI / 180.0))

            func _fail(message: String) -> void:
                printerr(message)
                quit(1)
            """;
}
