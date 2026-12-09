package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

/** Generates shared strict-scene parity fixtures for native and runtime validation. */
public final class Game3DTriggerSchemaSmoke {
    private static final JsonArray FIXTURES = new JsonArray();
    private static final String POSE = """
        [{"op":"move_xyz","args":[2,{"op":"number","args":[1]},
          {"op":"number","args":[0]},{"op":"number","args":[0]}]}]
        """;

    public static void main(String[] args) throws Exception {
        JsonObject mixed = scene();
        add(mixed, "cube");
        add(mixed, "character");
        add(mixed, "hud_button");
        add(mixed, "camera");
        add(mixed, "collider_box");
        expect("existing mixed scene", true, mixed);
        JsonObject trigger = add(mixed, "trigger_box");
        trigger.add("position", value("[2,0.5,-9]"));
        trigger.add("rotation", value("[0,35,0]"));
        trigger.add("scale", value("[0.01,2,100]"));
        trigger.addProperty("active", false);
        trigger.addProperty("visible", false);
        expect("trigger generic pose, positive non-unit scale, flags", true, mixed);
        JsonObject copy = mixed.deepCopy();
        add(copy, "trigger_box");
        expect("second trigger rejected", false, copy);
        copy = mixed.deepCopy();
        get(copy, 6).addProperty("parent_id", 1);
        expect("trigger cannot have parent", false, copy);
        copy = mixed.deepCopy();
        get(copy, 1).addProperty("parent_id", 6);
        expect("trigger cannot have child", false, copy);
        copy = mixed.deepCopy();
        get(copy, 6).add("scale", value("[1,0,1]"));
        expect("volume dimensions strictly positive", false, copy);
        copy = mixed.deepCopy();
        get(copy, 6).addProperty("active", 1);
        expect("active must be boolean", false, copy);
        copy = mixed.deepCopy();
        get(copy, 6).add("trigger_box", value("{}"));
        expect("no extra shape payload", false, copy);

        copy = mixed.deepCopy();
        copy.add("program", value("{\"trigger_enter\":" + POSE + ",\"trigger_exit\":" + POSE
                + ",\"button_press\":" + POSE + ",\"start\":[],\"update\":[]}"));
        expect("trigger enter and exit coexist with all previous roots", true, copy);
        copy.getAsJsonArray("objects").remove(5);
        expect("orphan trigger events remain editable for cleanup", true, copy);
        copy = mixed.deepCopy();
        copy.add("program", value("{\"start\":" + POSE.replace("[2,", "[6,") + "}"));
        expect("trigger itself accepts world movement", true, copy);
        copy = mixed.deepCopy();
        copy.add("program", value("{\"trigger_enter\":" + POSE.replace("[2,", "[99,") + "}"));
        expect("trigger events still validate missing object operands", false, copy);
        copy.add("program", value("{\"trigger_enter\":" + POSE.replace("[2,", "[3,") + "}"));
        expect("trigger events cannot move HUD widgets in world space", false, copy);
        copy.add("program", value("{\"trigger_enter\":" + POSE.replace("[2,", "[6,").replace("move_xyz", "set_velocity") + "}"));
        expect("trigger volume is not a character", false, copy);
        copy.add("program", value("{\"trigger_unknown\":" + POSE + "}"));
        expect("unknown event rejected", false, copy);

        if (args.length > 0) Files.writeString(Path.of(args[0]), FIXTURES.toString());
        for (var item : FIXTURES) {
            JsonObject fixture = item.getAsJsonObject();
            boolean accepted = false;
            try {
                GodotSceneGraphValidator.validate(fixture.getAsJsonObject("scene"));
                accepted = true;
            } catch (GodotProjectArchive.InvalidSceneException ignored) { }
            if (accepted != fixture.get("expected").getAsBoolean()) throw new AssertionError(fixture.get("label").getAsString());
        }
        checkEvent("trigger_enter", "Ao entrar no gatilho");
        checkEvent("trigger_exit", "Ao sair do gatilho");
        System.out.println("PASS Java: " + FIXTURES.size() + " shared trigger cases and native event labels.");
    }

    private static void checkEvent(String event, String label) {
        var entry = Game3DBlockCatalog.findEvent(event);
        if (entry == null || !label.equals(entry.title())) throw new AssertionError(label);
    }

    private static JsonObject scene() {
        return value("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """).getAsJsonObject();
    }

    private static JsonObject add(JsonObject scene, String shape) {
        int id = scene.get("next_id").getAsInt();
        var record = value(String.format("""
            {"id":%d,"parent_id":0,"shape":"%s","name":"Objeto %d","tags":[],
              "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}
            """, id, shape, id)).getAsJsonObject();
        scene.getAsJsonArray("objects").add(record);
        scene.addProperty("next_id", id + 1);
        return record;
    }

    private static JsonObject get(JsonObject scene, int id) {
        return scene.getAsJsonArray("objects").get(id - 1).getAsJsonObject();
    }

    private static com.google.gson.JsonElement value(String json) {
        return JsonParser.parseString(json);
    }

    private static void expect(String label, boolean accepted, JsonObject scene) {
        var fixture = new JsonObject();
        fixture.addProperty("label", label);
        fixture.addProperty("expected", accepted);
        fixture.add("scene", scene.deepCopy());
        FIXTURES.add(fixture);
    }
}
