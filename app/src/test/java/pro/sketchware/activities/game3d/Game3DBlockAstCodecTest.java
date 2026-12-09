package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static pro.sketchware.activities.game3d.Game3DBlockAstCodec.*;

public class Game3DBlockAstCodecTest {
    @Test
    public void roundTripsLiteralSceneIdsInNestedEventStacks() {
        var program = json("""
            {"button_press":[{"op":"switch_scene","args":[12]}],
             "trigger_enter":[{"op":"if","args":[{"op":"boolean","args":[true]}],
               "body":[{"op":"switch_scene","args":[2147483647]}],
               "else":[{"op":"switch_scene","args":[12]}]}]}
            """);
        assertEquals(program, encode(decode(program)));
        assertEquals(java.util.Set.of(12, Integer.MAX_VALUE), sceneTargetIds(program));
        assertEquals(java.util.Set.of(), sceneTargetIds(new JsonObject()));
        for (String event : List.of("start", "update")) {
            invalidAst("{\"" + event + "\":[{\"op\":\"repeat\",\"args\":[{\"op\":\"number\",\"args\":[1]}],"
                    + "\"body\":[{\"op\":\"switch_scene\",\"args\":[12]}]}]}");
        }
        for (String bad : List.of("0", "-1", "2147483648", "12.25", "\"12\"", "null", "{}",
                "{\"op\":\"number\",\"args\":[12]}")) {
            invalidAst("{\"trigger_exit\":[{\"op\":\"switch_scene\",\"args\":[" + bad + "]}]}");
        }
        for (String bad : List.of("", "@2")) {
            var invalid = new Workspace(Map.of("button_press", 1), List.of(
                    bean(1, "switch_scene", " ", List.of(bad), -1, -1, -1),
                    bean(2, "number", "d", List.of("12"), -1, -1, -1)));
            assertThrows(IllegalArgumentException.class, () -> encode(invalid));
        }
    }

    @Test
    public void roundTripsNativeStacksReportersElseBranchesAndObjectIds() {
        var ast = json("""
            {"start":[{"op":"set_var","args":["vel",{"op":"number","args":[2]}]}],
             "update":[{"op":"if","args":[{"op":"less_than","args":[
               {"op":"get_x","args":[2147483647]},{"op":"get_var","args":["vel"]}]}],
               "body":[{"op":"move_xyz","args":[2147483647,
                 {"op":"number","args":[0]},{"op":"number","args":[1]},{"op":"number","args":[-2]}]}],
               "else":[{"op":"set_var","args":["vel",{"op":"number","args":[-1]}]}]},
              {"op":"repeat","args":[{"op":"number","args":[2]}],"body":[]}]}
            """);
        Workspace flat = decode(ast);
        assertEquals(ast, encode(flat));
        var branch = flat.blocks().stream().filter(block -> block.opCode().equals("ifElse")).findFirst().orElseThrow();
        assertEquals("e", branch.type());
        assertTrue(branch.subStack1() > 0);
        assertTrue(branch.subStack2() > 0);
        assertTrue(branch.nextBlock() > 0);
        var onlyIf = json("""
            {"start":[{"op":"if","args":[{"op":"boolean","args":[true]}],"body":[]}]}
            """);
        assertEquals(onlyIf, encode(decode(onlyIf)));
        var emptyElse = json("""
            {"start":[{"op":"if","args":[{"op":"boolean","args":[true]}],"body":[],"else":[]}]}
            """);
        assertEquals(emptyElse, encode(decode(emptyElse)));
    }

    @Test
    public void ignoresDetachedBlocksAndNormalizesInlineNumericSockets() {
        Workspace flat = new Workspace(Map.of("start", 1, "update", -1), List.of(
                bean(1, "set_xyz", " ", List.of("8", "1.5", "@2", "-2e-1"), -1, -1, -1),
                bean(2, "get_z", "d", List.of("8"), -1, -1, -1),
                bean(3, "not_runtime_code", "c", List.of(""), 3, 3, 3)));
        var ast = encode(flat);
        assertEquals(json("""
            {"start":[{"op":"set_xyz","args":[8,{"op":"number","args":[1.5]},
            {"op":"get_z","args":[8]},{"op":"number","args":[-0.2]}]}],"update":[]}
            """), ast);
        assertEquals(ast, encode(decode(ast)));
    }

    @Test
    public void rejectsDanglingSharedCyclicAndWrongShapeNativeReferences() {
        var self = bean(1, "repeat", "c", List.of("1"), -1, 1, -1);
        invalidNative(self);
        invalidNative(bean(1, "set_var", " ", List.of("a", "@9"), -1, -1, -1));
        invalidNative(bean(1, "set_var", " ", List.of("a", "@2"), 2, -1, -1),
                bean(2, "number", "d", List.of("3"), -1, -1, -1));
        invalidNative(bean(1, "set_xyz", " ", List.of("1", "@2", "@2", "0"), -1, -1, -1),
                bean(2, "number", "d", List.of("3"), -1, -1, -1));
        invalidNative(bean(1, "set_var", " ", List.of("a", "@2"), -1, -1, -1),
                bean(2, "boolean", "b", List.of("true"), -1, -1, -1));
        invalidNative(bean(1, "set_var", " ", List.of("a", "@2"), -1, -1, -1),
                bean(2, "number", "d", List.of("0"), 9, -1, -1));
        invalidNative(bean(1, "if", "e", List.of("@2"), -1, -1, -1),
                bean(2, "boolean", "b", List.of("true"), -1, -1, -1));
        invalidNative(bean(1, "ifElse", "c", List.of("@2"), -1, -1, -1),
                bean(2, "boolean", "b", List.of("true"), -1, -1, -1));
    }

    @Test
    public void rejectsWrongAstTypesSchemaAndInvalidStaticLimits() {
        invalidAst("""
            {"start":[{"op":"set_var","args":["a",2]}]}
            """);
        invalidAst("""
            {"start":[{"op":"set_var","args":["a",{"op":"get_var","args":["b"]}]}]}
            """);
        invalidAst("""
            {"start":[{"op":"if","args":[{"op":"number","args":[1]}],"body":[]}]}
            """);
        invalidAst("""
            {"start":[{"op":"repeat","args":[{"op":"number","args":[129]}],"body":[]}]}
            """);
        invalidAst("""
            {"start":[{"op":"repeat","args":[{"op":"number","args":[1]}],"body":[],"else":[]}]}
            """);
        invalidAst("""
            {"start":[{"op":"repeat","args":[{"op":"number","args":[1]}],"body":{} }]}
            """);
        invalidAst("""
            {"finish":[]}
            """);
        var repeated = json("""
            {"op":"set_var","args":["a",{"op":"number","args":[0]}]}
            """);
        var shared = new JsonArray();
        shared.add(repeated);
        shared.add(repeated);
        var program = new JsonObject();
        program.add("start", shared);
        assertThrows(IllegalArgumentException.class, () -> decode(program));
    }

    @Test
    public void boundsNodeCountAndDepth() {
        var program = new JsonObject();
        var start = new JsonArray();
        program.add("start", start);
        for (int i = 0; i < 192; i++) {
            start.add(json("{\"op\":\"set_var\",\"args\":[\"a\",{\"op\":\"number\",\"args\":[1]}]}"));
        }
        assertEquals(384, decode(program).blocks().size());
        start.add(json("{\"op\":\"set_var\",\"args\":[\"a\",{\"op\":\"number\",\"args\":[1]}]}"));
        assertThrows(IllegalArgumentException.class, () -> decode(program));

        String nested = "{\"op\":\"number\",\"args\":[0]}";
        for (int i = 0; i < 14; i++) {
            nested = "{\"op\":\"add\",\"args\":[" + nested + ",{\"op\":\"number\",\"args\":[1]}]}";
        }
        String prefix = "{\"start\":[{\"op\":\"set_var\",\"args\":[\"a\",";
        assertEquals(30, decode(json(prefix + nested + "]}]}")).blocks().size());
        invalidAst(prefix + "{\"op\":\"add\",\"args\":[" + nested + "," + nested + "]}]}]}");
    }

    private static NativeBlock bean(int id, String op, String type, List<String> args, int next, int first, int second) {
        return new NativeBlock(Integer.toString(id), op, "", type, 0, args, next, first, second);
    }

    private static JsonObject json(String source) { return JsonParser.parseString(source).getAsJsonObject(); }

    private static void invalidAst(String source) {
        assertThrows(IllegalArgumentException.class, () -> decode(json(source)));
    }

    private static void invalidNative(NativeBlock... blocks) {
        assertThrows(IllegalArgumentException.class, () -> encode(new Workspace(Map.of("start", 1), List.of(blocks))));
    }
}
