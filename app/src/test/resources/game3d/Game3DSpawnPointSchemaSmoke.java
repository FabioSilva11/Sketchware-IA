package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;

/** View-free fixture generator, consumed by both Java and Godot strict scene parsers. */
public final class Game3DSpawnPointSchemaSmoke {
    private static final JsonArray FIXTURES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject scene = object("""
            {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
            """);
        add(scene, "character");
        add(scene, "cube");
        expect("legacy character has no link", true, scene);
        JsonObject marker = add(scene, "spawn_point");
        marker.add("position", JsonParser.parseString("[-12,2,10]"));
        expect("marker alone does not create link", true, scene);
        get(scene, 0).addProperty("spawn_point_id", 3);
        expect("forward linked marker", true, scene);
        JsonObject invert = scene.deepCopy();
        var first = invert.getAsJsonArray("objects").remove(0);
        invert.getAsJsonArray("objects").add(first);
        expect("backward linked marker", true, invert);
        marker.addProperty("active", false);
        marker.addProperty("visible", false);
        get(scene, 0).add("character_controls", object("{\"speed\":5,\"jump\":7}"));
        expect("inactive hidden marker, simultaneous character controls", true, scene);

        for (String target : new String[] {"0", "-1", "2", "4", "3.5", "\"3\"", "null", "true", "2147483648"}) {
            JsonObject copy = scene.deepCopy();
            get(copy, 0).add("spawn_point_id", JsonParser.parseString(target));
            expect("invalid spawn reference " + target, false, copy);
        }
        JsonObject copy = scene.deepCopy();
        copy.getAsJsonArray("objects").remove(2);
        expect("cannot delete referenced marker", false, copy);
        get(copy, 0).remove("spawn_point_id");
        expect("unlink allows removal", true, copy);
        copy = scene.deepCopy();
        get(copy, 1).addProperty("spawn_point_id", 3);
        expect("only character has link", false, copy);
        copy = scene.deepCopy();
        get(copy, 0).addProperty("surprise", true);
        expect("character remains strict with controls and spawn link", false, copy);
        copy = scene.deepCopy();
        get(copy, 2).addProperty("parent_id", 2);
        expect("marker stays a root", false, copy);
        copy = scene.deepCopy();
        get(copy, 1).addProperty("parent_id", 3);
        expect("marker stays a leaf", false, copy);
        copy = scene.deepCopy();
        get(copy, 2).add("scale", JsonParser.parseString("[1,2,1]"));
        expect("marker has unit scale", false, copy);
        copy = scene.deepCopy();
        add(copy, "spawn_point");
        expect("second marker denied", false, copy);
        copy = scene.deepCopy();
        copy.add("program", object("""
            {"start":[{"op":"move_xyz","args":[3,{"op":"get_x","args":[3]},
              {"op":"number","args":[0]},{"op":"number","args":[0]}]}]}
            """));
        expect("marker is a normal world pose target", true, copy);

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
        System.out.println("PASS Java: " + FIXTURES.size() + " shared authored spawn cases.");
    }

    private static JsonObject add(JsonObject scene, String shape) {
        int id = scene.get("next_id").getAsInt();
        var record = object(String.format("""
            {"id":%d,"parent_id":0,"shape":"%s","name":"Objeto %d","tags":[],
              "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}
            """, id, shape, id));
        scene.getAsJsonArray("objects").add(record);
        scene.addProperty("next_id", id + 1);
        return record;
    }

    private static JsonObject object(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    private static JsonObject get(JsonObject scene, int index) {
        return scene.getAsJsonArray("objects").get(index).getAsJsonObject();
    }

    private static void expect(String label, boolean accepted, JsonObject scene) {
        var fixture = new JsonObject();
        fixture.addProperty("label", label);
        fixture.addProperty("expected", accepted);
        fixture.add("scene", scene.deepCopy());
        FIXTURES.add(fixture);
    }
}
