package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared validator fixtures for collider_box (no Android dependencies). */
public final class Game3DColliderBoxSchemaSmoke {
    private static final JsonArray FIXTURES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject base = scene();
        add(base, "character");
        add(base, "hud_button");
        add(base, "camera");
        add(base, "point_light");
        add(base, "cube");
        expect("other world and HUD shapes still valid", true, base);
        JsonObject box = add(base, "collider_box");
        box.add("position", value("[1000,-1000,1.5]"));
        box.add("rotation", value("[0,-45,180]"));
        box.add("scale", value("[0.01,2.5,100]"));
        box.addProperty("active", false);
        box.addProperty("visible", false);
        expect("non-unit positive dims, full pose and generic flags", true, base);

        JsonObject copy = base.deepCopy();
        get(copy, 6).addProperty("parent_id", 5);
        expect("cannot be child", false, copy);
        copy = base.deepCopy();
        get(copy, 5).addProperty("parent_id", 6);
        expect("cannot have child", false, copy);
        copy = base.deepCopy();
        get(copy, 6).add("scale", value("[0,1,1]"));
        expect("zero dimension rejected", false, copy);
        copy = base.deepCopy();
        get(copy, 6).add("scale", value("[1,100.001,1]"));
        expect("oversized dimension rejected", false, copy);
        copy = base.deepCopy();
        get(copy, 6).addProperty("active", 1);
        expect("flags must be boolean", false, copy);
        copy = base.deepCopy();
        get(copy, 6).add("box_collider", value("{\"center\":[0,0,0],\"size\":[1,1,1]}"));
        expect("no GLB box field", false, copy);
        copy = base.deepCopy();
        get(copy, 6).add("surprise", value("{}"));
        expect("no extra fields", false, copy);
        copy = base.deepCopy();
        get(copy, 6).remove("visible");
        get(copy, 6).addProperty("ghost", true);
        expect("cannot replace required flags with same-count extra fields", false, copy);

        copy = base.deepCopy();
        copy.add("program", value("""
            {"start":[{"op":"set_xyz","args":[6,
                {"op":"get_x","args":[6]}, {"op":"number","args":[1]}, {"op":"number","args":[0]}]}]}
            """));
        expect("standard world target", true, copy);
        copy = base.deepCopy();
        copy.add("program", value("""
            {"start":[{"op":"set_velocity","args":[6,
                {"op":"number","args":[1]}, {"op":"number","args":[1]}, {"op":"number","args":[0]}]}]}
            """));
        expect("character opcode excludes collider", false, copy);
        copy = base.deepCopy();
        copy.add("program", value("""
            {"start":[{"op":"set_xyz","args":[6,
                {"op":"joystick_x","args":[6]}, {"op":"number","args":[1]}, {"op":"number","args":[0]}]}]}
            """));
        expect("HUD reporter excludes collider", false, copy);
        copy = base.deepCopy();
        get(copy, 2).add("scale", value("[1,2,1]"));
        expect("HUD unit scale unchanged", false, copy);
        copy = base.deepCopy();
        get(copy, 3).add("scale", value("[1,2,1]"));
        expect("camera unit scale unchanged", false, copy);
        copy = base.deepCopy();
        get(copy, 4).add("scale", value("[1,2,1]"));
        expect("point light unit scale unchanged", false, copy);
        for (int i = 1; i < 24; i++) add(base, "collider_box");
        expect("24 boxes allowed in mixed scene", true, base);
        add(base, "collider_box");
        expect("25 boxes rejected", false, base);

        if (args.length > 0) Files.writeString(Path.of(args[0]), FIXTURES.toString());
        for (var item : FIXTURES) {
            JsonObject fixture = item.getAsJsonObject();
            boolean expected = fixture.get("expected").getAsBoolean();
            boolean accepted = false;
            try {
                GodotSceneGraphValidator.validate(fixture.getAsJsonObject("scene"));
                accepted = true;
            } catch (GodotProjectArchive.InvalidSceneException ignored) { }
            if (accepted != expected) throw new AssertionError(fixture.get("label").getAsString());
        }
        System.out.println("PASS Java: " + FIXTURES.size() + " shared collider-box acceptance cases.");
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
        if ("point_light".equals(shape)) {
            record.add("point_light", value("{\"color\":\"#FFFFFF\",\"energy\":1.4,\"range\":6.0}"));
        }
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
