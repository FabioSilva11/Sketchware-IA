package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Generates and validates the shared Java/Godot fixture corpus. */
public final class Game3DHudSchemaParitySmoke {
    private static final JsonArray CASES = new JsonArray();

    public static void main(String[] args) throws Exception {
        JsonObject scene = obj("""
            {"version":4,"next_id":5,"objects":[
              {"id":1,"parent_id":0,"name":"Jogador","shape":"character","tags":[],
               "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]},
              {"id":2,"parent_id":0,"name":"Andar","shape":"hud_joystick","tags":[],
               "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]},
              {"id":3,"parent_id":0,"name":"Pular","shape":"hud_button","tags":["interface"],
               "active":true,"visible":false,"locked":true,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]},
              {"id":4,"parent_id":0,"name":"Caixa","shape":"cube","tags":[],
               "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}],
             "goal":null,"scripts":{"start":[],"goal":[]}}
            """);
        verify("HUD objects are inert without a program", scene, true);
        for (String hud : List.of("hud_joystick", "hud_button")) {
            JsonObject bad = scene.deepCopy();
            record(bad, 4).addProperty("shape", hud);
            verify("duplicate singleton " + hud, bad, false);
        }
        for (int hud : List.of(2, 3)) {
            JsonObject child = scene.deepCopy();
            record(child, hud).addProperty("parent_id", 4);
            verify("HUD under world object " + hud, child, false);
            JsonObject parent = scene.deepCopy();
            record(parent, 4).addProperty("parent_id", hud);
            verify("world object under HUD " + hud, parent, false);
            for (String field : List.of("position", "rotation", "scale")) {
                JsonObject transform = scene.deepCopy();
                record(transform, hud).add(field, JsonParser.parseString("[2,2,2]"));
                verify("HUD world " + field + " " + hud, transform, false);
            }
            JsonObject collider = scene.deepCopy();
            record(collider, hud).add("box_collider", obj("{\"center\":[0,0,0],\"size\":[1,1,1]}"));
            verify("HUD collider " + hud, collider, false);
        }
        String program = """
            {"update":[{
              "op":"if",
              "args":[{"op":"and","args":[{"op":"button_pressed","args":[3]},{"op":"is_grounded","args":[1]}]}],
              "body":[{"op":"set_velocity","args":[1,
                 {"op":"multiply","args":[{"op":"joystick_x","args":[2]},{"op":"number","args":[6]}]},
                 {"op":"number","args":[8]},
                 {"op":"joystick_y","args":[2]}]}],
              "else":[{"op":"set_velocity","args":[1,
                 {"op":"joystick_x","args":[2]},
                 {"op":"get_velocity_y","args":[1]},
                 {"op":"joystick_y","args":[2]}]}]}]}
            """;
        verifyProgram("nested button + grounded + joystick + velocity program", scene, program, true);
        for (String reporter : List.of("joystick_x", "joystick_y", "button_pressed", "is_grounded", "get_velocity_y")) {
            int target = reporter.startsWith("joystick") ? 2 : reporter.equals("button_pressed") ? 3 : 1;
            for (String wrong : List.of("4", "5", "2.25", "\""+target+"\"")) {
                verifyProgram("bad nested " + reporter + " ID " + wrong, scene,
                        program.replace("\"op\":\""+reporter+"\",\"args\":["+target+"]",
                                        "\"op\":\""+reporter+"\",\"args\":["+wrong+"]"), false);
            }
        }
        verifyProgram("joystick reporter cannot read a button", scene, program.replace("\"op\":\"joystick_x\",\"args\":[2]", "\"op\":\"joystick_x\",\"args\":[3]"), false);
        verifyProgram("button reporter cannot read a joystick", scene, program.replace("\"op\":\"button_pressed\",\"args\":[3]", "\"op\":\"button_pressed\",\"args\":[2]"), false);
        verifyProgram("world transform can't target HUD", scene, program.replace("\"op\":\"set_velocity\",\"args\":[1,", "\"op\":\"set_xyz\",\"args\":[2,"), false);
        verifyProgram("nested world position can't target HUD", scene, program.replace("\"op\":\"get_velocity_y\",\"args\":[1]", "\"op\":\"get_y\",\"args\":[3]"), false);
        verifyProgram("world position still allows a cube", scene, program.replace("\"op\":\"get_velocity_y\",\"args\":[1]", "\"op\":\"get_y\",\"args\":[4]"), true);
        verifyProgram("legacy binding schema can load without translating", scene, "{\"start\":[{\"op\":\"bind_jump\",\"args\":[1]}]}", true);
        Files.writeString(Path.of(args[0]), CASES.toString());
        System.out.println("PASS: validated " + CASES.size() + " scene/program fixtures in Java.");
    }

    private static JsonObject obj(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
    private static JsonObject record(JsonObject scene, int id) {
        return scene.getAsJsonArray("objects").get(id - 1).getAsJsonObject();
    }
    private static void verifyProgram(String label, JsonObject base, String program, boolean expected) throws Exception {
        JsonObject scene = base.deepCopy();
        scene.add("program", obj(program));
        verify(label, scene, expected);
    }
    private static void verify(String label, JsonObject scene, boolean expected) throws Exception {
        boolean accepted;
        try {
            accepted = GodotSceneGraphValidator.parse(scene.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).equals(scene);
        } catch (GodotProjectArchive.InvalidSceneException invalid) {
            accepted = false;
        }
        if (accepted != expected) throw new AssertionError(label + "; accepted=" + accepted);
        var fixture = new JsonObject();
        fixture.addProperty("label", label);
        fixture.addProperty("expected", expected);
        fixture.add("scene", scene.deepCopy());
        CASES.add(fixture);
    }
}
