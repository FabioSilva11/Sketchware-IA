package pro.sketchware.activities.game3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonObject;
import org.junit.Test;
import java.nio.charset.StandardCharsets;

public final class GodotSceneGraphValidatorTest {
    @Test
    public void acceptsCanonicalHierarchyFlagsTransformsAndScripts() throws Exception {
        String valid = scene(3, node(2, 1) + "," + node(1, 0));
        JsonObject first = parse(valid);
        first.getAsJsonArray("objects").get(0).getAsJsonObject().addProperty("id", 999);
        assertEquals(2, parse(valid).getAsJsonArray("objects").get(0).getAsJsonObject().get("id").getAsInt());
        parse(scene(2147483648L, node(2147483647, 0)).replace("[1.5,0,-2]", "[1000,0,-1000]"));
        parse(scene(1, "").replace("[1,0,-2]", "null"));
    }

    @Test
    public void rejectsMalformedIdsParentsAndCycles() {
        invalid(scene(3, node(1, 2) + "," + node(2, 1)));
        invalid(scene(3, node(1, 1)));
        invalid(scene(3, node(1, 2)));
        invalid(scene(3, node(1, 0) + "," + node(1, 0)));
        invalid(scene(1, node(1, 0)));
        invalid(scene(3, node(1, 0)).replace("\"id\":1", "\"id\":1.5"));
        invalid(scene(2147483649L, node(1, 0)));
        StringBuilder tooMany = new StringBuilder();
        for (int id = 1; id <= 257; id++) {
            if (id != 1) tooMany.append(",");
            tooMany.append(node(id, 0));
        }
        invalid(scene(258, tooMany.toString()));
    }

    @Test
    public void rejectsMalformedSchemaAxesFlagsAndBlocks() {
        String base = scene(2, node(1, 0));
        invalid(base.replace("\"version\":4", "\"version\":3"));
        invalid(base.replace("\"version\":4", "\"version\":4,\"version\":4"));
        invalid(base.replace("\"version\":4", "\"version\":\"4\""));
        invalid(base.replace("\"active\":false", "\"active\":0"));
        invalid(base.replace("\"active\":false,", ""));
        invalid(base.replace("\"active\":false", "\"active\":false,\"surprise\":true"));
        invalid(base.replace("\"shape\":\"group\"", "\"shape\":\"mesh-from-url\""));
        invalid(base.replace("\"name\":\"Ação\"", "\"name\":\" \""));
        invalid(base.replace("\"name\":\"Ação\"", "\"name\":\"A\\n\""));
        invalid(base.replace("[\"jogador\"]", "[\"jogador\",\"jogador\"]"));
        invalid(base.replace("[1.5,0,-2]", "[1,0]"));
        invalid(base.replace("[1.5,0,-2]", "[1,0,1000.01]"));
        invalid(base.replace("[1.5,0,-2]", "[1,0,1e309]"));
        invalid(base.replace("[45,-90,0]", "[360000.01,-90,0]"));
        invalid(base.replace("[0.01,2,4]", "[0,2,4]"));
        invalid(base.replace("[1,0,-2]", "[1,1,-2]"));
        invalid(base.replace("[1,0,-2]", "[6,0,-2]"));
        invalid(base.replace("\"start\":[{\"op\":\"win\"}]", "\"goal\":[{\"op\":\"win\"}]"));
        invalid(base + " {}");
        invalid(base + "/* comment */");
        invalid(base.replace("\"Ação\"", "'Ação'"));
        invalid(" ".repeat(1024 * 1024) + base);
        assertThrows(GodotProjectArchive.InvalidSceneException.class,
                () -> GodotSceneGraphValidator.parse(new byte[] {(byte) 0xc3, (byte) 0x28}));
    }

    @Test
    public void optionalTypedProgramRequiresExistingSceneIdsAndStrictAst() throws Exception {
        String base = scene(2, node(1, 0));
        String move = """
            {"start":[{"op":"move_xyz","args":[1,{"op":"number","args":[1]},
              {"op":"number","args":[0]},{"op":"get_z","args":[1]}]}]}
            """;
        JsonObject accepted = parse(withProgram(base, move));
        assertEquals(1, accepted.getAsJsonObject("program").getAsJsonArray("start").size());
        assertEquals(false, parse(base).has("program"));
        parse(withProgram(base, "{}"));
        invalid(withProgram(base, "null"));
        invalid(withProgram(base, "[]"));
        invalid(withProgram(base, "{\"start\":[],\"start\":[]}"));
        invalid(withProgram(base, move.replace("[1,{", "[2,{")));
        invalid(withProgram(base, move.replace("get_z\",\"args\":[1]", "get_z\",\"args\":[2]")));
        invalid(withProgram(base, move.replace("\"number\"", "\"boolean\"")));
        invalid(withProgram(base, "{\"goal\":[]}"));
        invalid(withProgram(base, "{\"start\":[{\"op\":\"set_var\",\"args\":[\"ok\","
                + "{\"op\":\"get_var\",\"args\":[\"undeclared\"]}]}]}"));
        invalid(withProgram(base, "{\"start\":[{\"op\":\"set_var\",\"op\":\"set_var\",\"args\":[\"v\","
                + "{\"op\":\"number\",\"args\":[1]}]}]}"));
    }

    @Test
    public void programLimitsApplyAcrossNodesAndJsonDepth() throws Exception {
        String base = scene(2, node(1, 0));
        String one = "{\"op\":\"set_var\",\"args\":[\"v\",{\"op\":\"number\",\"args\":[0]}]}";
        String max = String.join(",", java.util.Collections.nCopies(192, one));
        parse(withProgram(base, "{\"start\":[" + max + "]}"));
        invalid(withProgram(base, "{\"start\":[" + max + "],\"update\":[" + one + "]}"));
        String expression = "{\"op\":\"number\",\"args\":[0]}";
        for (int i = 0; i < 14; i++) {
            expression = "{\"op\":\"add\",\"args\":[" + expression + ",{\"op\":\"number\",\"args\":[0]}]}";
        }
        String prefix = "{\"start\":[{\"op\":\"set_var\",\"args\":[\"v\",";
        parse(withProgram(base, prefix + expression + "]}]}"));
        invalid(withProgram(base, prefix + "{\"op\":\"add\",\"args\":[" + expression + "," + expression + "]}]}]}"));
    }

    private static String withProgram(String scene, String program) {
        return scene.substring(0, scene.length() - 1) + ",\"program\":" + program + "}";
    }

    private static JsonObject parse(String source) throws Exception {
        return GodotSceneGraphValidator.parse(source.getBytes(StandardCharsets.UTF_8));
    }

    private static void invalid(String source) {
        assertThrows(GodotProjectArchive.InvalidSceneException.class, () -> parse(source));
    }

    private static String scene(long next, String entries) {
        return "{\"version\":4,\"next_id\":" + next + ",\"objects\":[" + entries + "],"
                + "\"goal\":[1,0,-2],\"scripts\":{\"start\":[{\"op\":\"win\"}]}}";
    }

    private static String node(int id, int parent) {
        return "{\"id\":" + id + ",\"parent_id\":" + parent
                + ",\"name\":\"Ação\",\"shape\":\"group\",\"tags\":[\"jogador\"],"
                + "\"active\":false,\"visible\":true,\"locked\":false,"
                + "\"position\":[1.5,0,-2],\"rotation\":[45,-90,0],\"scale\":[0.01,2,4]}";
    }
}
