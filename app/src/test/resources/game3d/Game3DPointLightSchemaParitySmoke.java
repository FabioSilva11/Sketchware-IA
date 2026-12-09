package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Emits identical persisted point light cases for Java/Godot schema verification. */
public final class Game3DPointLightSchemaParitySmoke {
    private static final JsonArray FIXTURES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject scene = JsonParser.parseString("""
            {"version":4,"next_id":3,"objects":[
              {"id":1,"parent_id":0,"shape":"point_light","name":"Luz pontual","tags":[],
               "active":true,"visible":true,"locked":false,"position":[2,1.8,-4],"rotation":[0,0,0],"scale":[1,1,1],
               "point_light":{"color":"#FFFFFF","energy":1.4,"range":6}},
              {"id":2,"parent_id":0,"shape":"cube","name":"Cubo","tags":[],
               "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}],
             "goal":null,"scripts":{"start":[],"goal":[]}}
            """).getAsJsonObject();
        verify(scene, "initial point light", true, s -> {});
        verify(scene, "four point lights", true, s -> addLights(s, 3));
        verify(scene, "fifth point light", false, s -> addLights(s, 4));
        verify(scene, "light parent", false, s -> record(s, 1).addProperty("parent_id", 1));
        verify(scene, "light child", false, s -> record(s, 0).addProperty("parent_id", 2));
        verify(scene, "light scaling", false, s -> put(s, 0, "scale", "[1,1,1.01]"));
        verify(scene, "metadata missing", false, s -> record(s, 0).remove("point_light"));
        verify(scene, "metadata forbidden on cube", false, s -> record(s, 1).add("point_light", config(s).deepCopy()));
        verify(scene, "metadata unknown key", false, s -> config(s).addProperty("falloff", 1));
        verify(scene, "energy missing", false, s -> config(s).remove("energy"));
        verify(scene, "valid mixed case and boundaries", true, s -> {
            config(s).addProperty("color", "#bCA012");
            config(s).addProperty("energy", 0);
            config(s).addProperty("range", 30);
        });
        verify(scene, "valid other boundaries", true, s -> {
            config(s).addProperty("energy", 4);
            config(s).addProperty("range", 0.25);
        });
        for (String color : new String[] {"#FFF", "#FFFFFFFF", "FFFFFF", "#ZZ99FF", "#12345 ", "white"}) {
            verify(scene, "invalid color " + color, false, s -> config(s).addProperty("color", color));
        }
        verify(scene, "energy above limit", false, s -> config(s).addProperty("energy", 4.01));
        verify(scene, "energy below limit", false, s -> config(s).addProperty("energy", -0.01));
        verify(scene, "energy as string", false, s -> config(s).addProperty("energy", "3"));
        verify(scene, "range below limit", false, s -> config(s).addProperty("range", 0.24));
        verify(scene, "range above limit", false, s -> config(s).addProperty("range", 30.01));
        verify(scene, "range as boolean", false, s -> config(s).addProperty("range", true));
        Files.writeString(Path.of(args[0]), FIXTURES.toString());
        System.out.println("PASS: " + FIXTURES.size() + " portable Java point light fixtures.");
    }

    private static void addLights(JsonObject scene, int count) {
        for (int index = 0; index < count; index++) {
            JsonObject copy = record(scene, 0).deepCopy();
            copy.addProperty("id", 3 + index);
            if (index == 3) {
                copy.addProperty("active", false);
                copy.addProperty("visible", false);
            }
            scene.getAsJsonArray("objects").add(copy);
        }
        scene.addProperty("next_id", 3 + count);
    }

    private static JsonObject config(JsonObject scene) {
        return record(scene, 0).getAsJsonObject("point_light");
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
