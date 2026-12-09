package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

/** JVM validation and fixture generator for dynamic physics-box parity. */
public final class Game3DPhysicsBodySchemaSmoke {
    private static final JsonArray FIXTURES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject scene = object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """);
        add(scene, "cube");
        add(scene, "collider_box");
        add(scene, "hud_button");
        add(scene, "trigger_box");
        add(scene, "spawn_point");
        expect("existing mixed scene", true, scene);
        JsonObject body = add(scene, "physics_box");
        body.add("position", JsonParser.parseString("[2,4,-5]"));
        body.add("rotation", JsonParser.parseString("[1,45,-3]"));
        body.add("scale", JsonParser.parseString("[0.01,2,100]"));
        body.addProperty("active", false);
        body.addProperty("visible", false);
        expect("dynamic body with generic pose and flags", true, scene);

        for (String payload : new String[] {"null", "[]", "{}", "{\"mass\":1,\"gravity\":true,\"extra\":0}",
                "{\"mass\":0.09,\"gravity\":true}", "{\"mass\":100.001,\"gravity\":true}",
                "{\"mass\":\"1\",\"gravity\":true}", "{\"mass\":1,\"gravity\":1}", "{\"mass\":1}"}) {
            var copy = scene.deepCopy();
            get(copy, 6).add("rigid_body", JsonParser.parseString(payload));
            expect("reject payload " + payload, false, copy);
        }
        var copy = scene.deepCopy();
        get(copy, 6).remove("rigid_body");
        expect("payload mandatory", false, copy);
        copy = scene.deepCopy();
        get(copy, 1).add("rigid_body", object("{\"mass\":1,\"gravity\":true}"));
        expect("ordinary cube cannot carry body payload", false, copy);
        copy = scene.deepCopy();
        get(copy, 6).add("rigid_body", object("{\"mass\":0.1,\"gravity\":false}"));
        expect("lower mass bound and gravity off", true, copy);
        get(copy, 6).add("rigid_body", object("{\"mass\":100,\"gravity\":true}"));
        expect("upper mass bound", true, copy);
        copy = scene.deepCopy();
        get(copy, 6).addProperty("parent_id", 1);
        expect("body must be root", false, copy);
        copy = scene.deepCopy();
        get(copy, 1).addProperty("parent_id", 6);
        expect("body cannot have children", false, copy);
        copy = scene.deepCopy();
        get(copy, 6).add("scale", JsonParser.parseString("[1,0,1]"));
        expect("strictly positive dimensions", false, copy);
        copy = scene.deepCopy();
        copy.add("program", object("""
            {"start":[{"op":"set_xyz","args":[1,{"op":"get_x","args":[6]},
              {"op":"get_y","args":[6]},{"op":"get_z","args":[6]}]}]}
            """));
        expect("body is a read-only world pose target", true, copy);
        for (String opcode : new String[]{"set_xyz", "move_xyz", "set_velocity"}) {
            copy = scene.deepCopy();
            copy.add("program", object("""
                {"start":[{"op":"%s","args":[6,{"op":"number","args":[0]},
                 {"op":"number","args":[1]},{"op":"number","args":[0]}]}]}
                 """.formatted(opcode)));
            expect("solver-owned pose ignores no writes; reject " + opcode, false, copy);
        }
        for (int i = 1; i < 8; i++) add(scene, "physics_box");
        expect("8 bodies allowed", true, scene);
        add(scene, "physics_box");
        expect("9 bodies denied", false, scene);

        if (args.length > 0) Files.writeString(Path.of(args[0]), FIXTURES.toString());
        for (var item : FIXTURES) {
            var fixture = item.getAsJsonObject();
            boolean accepted = false;
            try {
                GodotSceneGraphValidator.validate(fixture.getAsJsonObject("scene"));
                accepted = true;
            } catch (GodotProjectArchive.InvalidSceneException ignored) { }
            if (accepted != fixture.get("expected").getAsBoolean()) throw new AssertionError(fixture.get("label").getAsString());
        }
        for (String op : new String[]{"get_x", "get_y", "get_z", "set_xyz", "move_xyz"}) {
            if (!Game3DBlockCatalog.acceptsObjectShape(op, "collider_box")
                    || Game3DBlockCatalog.acceptsObjectShape(op, "physics_box") != op.startsWith("get_")) {
                throw new AssertionError("Picker validation must distinguish body world read and write: " + op);
            }
        }
        System.out.println("PASS Java: " + FIXTURES.size() + " shared physics body cases and picker parity.");
    }

    private static JsonObject add(JsonObject scene, String shape) {
        int id = scene.get("next_id").getAsInt();
        var record = object(String.format("""
            {"id":%d,"parent_id":0,"shape":"%s","name":"Objeto %d","tags":[],
              "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}
            """, id, shape, id));
        if ("physics_box".equals(shape)) record.add("rigid_body", object("{\"mass\":1,\"gravity\":true}"));
        scene.getAsJsonArray("objects").add(record);
        scene.addProperty("next_id", id + 1);
        return record;
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static JsonObject get(JsonObject scene, int id) {
        return scene.getAsJsonArray("objects").get(id - 1).getAsJsonObject();
    }
    private static void expect(String label, boolean accepted, JsonObject scene) {
        var fixture = new JsonObject();
        fixture.addProperty("label", label);
        fixture.addProperty("expected", accepted);
        fixture.add("scene", scene.deepCopy());
        FIXTURES.add(fixture);
    }
}
