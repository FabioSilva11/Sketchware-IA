package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;

/** JVM compatibility check for saved graphs containing retired control links. */
public final class Game3DManualControlsSmoke {
    private static final String SCENE = """
        {"version":4,"next_id":3,"objects":[
          {"id":1,"parent_id":0,"name":"Personagem","shape":"character","tags":[],
           "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]},
          {"id":2,"parent_id":0,"name":"Caixa","shape":"cube","tags":[],
           "active":true,"visible":true,"locked":false,"position":[0,0,0],"rotation":[0,0,0],"scale":[1,1,1]}],
         "goal":null,"scripts":{"start":[],"goal":[]}}
        """;

    public static void main(String[] args) throws Exception {
        var scene = object(SCENE);
        GodotSceneGraphValidator.validate(scene);
        check(!scene.has("program"), "a character alone has no control program");
        for (String op : List.of("bind_joystick", "bind_jump")) {
            var definition = Game3DBlockCatalog.find(op);
            check(Game3DBlockCatalog.isRetired(op), "marked as retired");
            check("legacy_input".equals(definition.categoryId()) && definition.nativeDefaults().equals(List.of("")),
                    "retained for compatibility, not authoring");
            check(definition.accepts(List.of(Game3DBlockCatalog.ArgumentKind.OBJECT_ID), 0)
                    && definition.result() == Game3DBlockCatalog.ResultKind.STATEMENT, "native socket and statement shape");
            JsonObject program = object("{\"start\":[{\"op\":\"" + op + "\",\"args\":[1]}]}");
            check(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(program)).equals(program),
                    "no rewriting or automatic linking on round-trip");
            scene.add("program", program);
            GodotSceneGraphValidator.validate(scene);
            for (String invalid : List.of("2", "3", "0", "\"1\"", "{\"op\":\"number\",\"args\":[1]}")) {
                scene.add("program", object("{\"start\":[{\"op\":\"" + op + "\",\"args\":[" + invalid + "]}]}"));
                reject(scene);
            }
            var nonCharacter = object(SCENE.replace("\"shape\":\"character\"", "\"shape\":\"cube\""));
            nonCharacter.add("program", program);
            reject(nonCharacter);
        }
        scene.add("program", object("""
            {"start":[{"op":"bind_joystick","args":[1]},{"op":"bind_jump","args":[1]}]}
            """));
        GodotSceneGraphValidator.validate(scene);
        var document = new Game3DNativeDocument();
        check(document.load(scene), "reopen the authored scene");
        check(!document.delete(1) && document.getObject(1) != null,
                "a control target cannot be deleted while connected");
        check(document.setProgram(null) && document.delete(1), "removing the connections permits deletion");
        check(document.undo() && document.getObject(1) != null, "undo deletion after disconnecting");
        System.out.println("PASS: legacy control blocks can be removed from editable scenes; invalid targets remain rejected.");
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void reject(JsonObject scene) throws Exception {
        try {
            GodotSceneGraphValidator.validate(scene);
        } catch (GodotProjectArchive.InvalidSceneException expected) {
            return;
        }
        throw new AssertionError("Accepted invalid control link: " + scene.get("program"));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
