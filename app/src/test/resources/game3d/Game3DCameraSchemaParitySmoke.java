package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Emits identical persisted camera cases for Java/Godot schema verification. */
public final class Game3DCameraSchemaParitySmoke {
    private static final JsonArray FIXTURES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject scene = JsonParser.parseString("""
            {"version":4,"next_id":3,"objects":[
              {"id":1,"parent_id":0,"shape":"camera","name":"Câmera","tags":[],
               "active":false,"visible":true,"locked":false,"position":[2,3,-4],"rotation":[-18,0,0],"scale":[1,1,1]},
              {"id":2,"parent_id":0,"shape":"cube","name":"Cubo","tags":[],
               "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}],
             "goal":null,"scripts":{"start":[],"goal":[]}}
            """).getAsJsonObject();
        verify(scene, "initial inactive visible camera", true, s -> {});
        verify(scene, "custom camera uses world-position block and persists flags", true, s -> {
            record(s, 0).addProperty("active", true);
            record(s, 0).addProperty("visible", false);
            put(s, 0, "position", "[40,27,-60]");
            put(s, 0, "rotation", "[-20,175,5]");
            s.add("program", JsonParser.parseString(
                "{\"start\":[{\"op\":\"set_xyz\",\"args\":[1,{\"op\":\"number\",\"args\":[4]},{\"op\":\"number\",\"args\":[6]},{\"op\":\"number\",\"args\":[8]}]}]}"));
        });
        verify(scene, "two legacy cameras with one startup", true,
                s -> record(s, 1).addProperty("shape", "camera"));
        verify(scene, "legacy and explicit cameras with one startup", true, s -> {
            record(s, 0).addProperty("active", true);
            record(s, 1).addProperty("shape", "camera");
            record(s, 1).addProperty("camera_preview", false);
        });
        verify(scene, "explicit startup overrides legacy startup", true, s -> {
            record(s, 0).addProperty("active", true);
            record(s, 1).addProperty("shape", "camera");
            record(s, 1).addProperty("camera_preview", true);
        });
        verify(scene, "two competing explicit startup cameras", false, s -> {
            record(s, 0).addProperty("camera_preview", true);
            record(s, 1).addProperty("shape", "camera");
            record(s, 1).addProperty("camera_preview", true);
        });
        verify(scene, "camera startup flag must be boolean", false,
                s -> record(s, 0).addProperty("camera_preview", "false"));
        verify(scene, "camera startup flag is camera-only", false,
                s -> record(s, 1).addProperty("camera_preview", false));
        verify(scene, "camera as child", false, s -> record(s, 0).addProperty("parent_id", 2));
        verify(scene, "camera as parent", false, s -> record(s, 1).addProperty("parent_id", 1));
        verify(scene, "camera scaling", false, s -> put(s, 0, "scale", "[1,1.01,1]"));
        verify(scene, "camera nonfinite pose", false, s -> put(s, 0, "position", "[0,0,1e999]"));
        verify(scene, "camera collider unsupported", false, s -> put(s, 0, "box_collider", "{\"center\":[0,0,0],\"size\":[1,1,1]}"));
        Files.writeString(Path.of(args[0]), FIXTURES.toString());
        System.out.println("PASS: " + FIXTURES.size() + " portable Java camera fixtures.");
    }

    private static JsonObject record(JsonObject scene, int index) {
        return scene.getAsJsonArray("objects").get(index).getAsJsonObject();
    }

    private static void put(JsonObject scene, int index, String key, String value) {
        record(scene, index).add(key, JsonParser.parseString(value));
    }

    private static void verify(JsonObject base, String label, boolean expected, Consumer<JsonObject> configure) {
        JsonObject scene = base.deepCopy();
        configure.accept(scene);
        boolean accepted;
        try {
            accepted = GodotSceneGraphValidator.parse(scene.toString().getBytes(StandardCharsets.UTF_8)).equals(scene);
        } catch (GodotProjectArchive.InvalidSceneException invalid) {
            accepted = false;
        }
        if (accepted != expected) throw new AssertionError(label + "; accepted=" + accepted);
        JsonObject fixture = new JsonObject();
        fixture.addProperty("label", label);
        fixture.addProperty("expected", expected);
        fixture.add("scene", scene);
        FIXTURES.add(fixture);
    }
}
