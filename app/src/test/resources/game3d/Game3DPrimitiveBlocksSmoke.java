package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.*;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ResultKind.*;

public final class Game3DPrimitiveBlocksSmoke {
    public static void main(String[] args) {
        Map<String, String> shapes = Map.of(
                "joystick_x", "hud_joystick", "joystick_y", "hud_joystick",
                "button_pressed", "hud_button", "set_velocity", "character",
                "get_velocity_x", "character", "get_velocity_y", "character",
                "get_velocity_z", "character", "is_grounded", "character");
        Set<String> visible = Game3DBlockCatalog.categories().stream()
                .flatMap(c -> c.blocks().stream()).map(Game3DBlockCatalog.BlockDef::op)
                .collect(Collectors.toSet());
        check(visible.containsAll(shapes.keySet()), "primitive blocks available to author");
        for (String op : List.of("bind_joystick", "bind_jump")) {
            check(!visible.contains(op) && Game3DBlockCatalog.find(op).spec().startsWith("Legado:"),
                    "old behavior can be reopened but not added");
        }
        shapes.forEach((op, shape) -> {
            var def = Game3DBlockCatalog.find(op);
            check(shape.equals(Game3DBlockCatalog.requiredObjectShape(op)), "typed target for " + op);
            for (String actual : new String[] {"character", "hud_joystick", "hud_button", "cube", null}) {
                check(Game3DBlockCatalog.acceptsObjectShape(op, actual) == shape.equals(actual),
                        "only exact shape accepted for " + op + ": " + actual);
            }
            check(def.matchesNativeSpec() && def.nativeDefaults().get(0).isEmpty(),
                    "typed picker with no implicit target for " + op);
            if ("set_velocity".equals(op)) {
                check(def.result() == STATEMENT && def.accepts(List.of(OBJECT_ID,
                        NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION), 0), "axis expressions");
            } else {
                boolean expectsBoolean = "button_pressed".equals(op) || "is_grounded".equals(op);
                check(def.result() == (expectsBoolean ? BOOLEAN : NUMBER) && def.accepts(List.of(OBJECT_ID), 0),
                        "typed reporter " + op);
            }
        });
        check(Game3DBlockCatalog.requiredObjectShape("move_xyz") == null, "no single shape for world slots");
        for (String op : List.of("move_xyz", "set_xyz", "get_x", "get_y", "get_z")) {
            check(Game3DBlockCatalog.acceptsObjectShape(op, "cube")
                    && Game3DBlockCatalog.acceptsObjectShape(op, "character"), "world targets supported for " + op);
            check(!Game3DBlockCatalog.acceptsObjectShape(op, "hud_joystick")
                    && !Game3DBlockCatalog.acceptsObjectShape(op, "hud_button")
                    && !Game3DBlockCatalog.acceptsObjectShape(op, null), "HUD and unknown world targets rejected for " + op);
        }
        var ast = JsonParser.parseString("""
                {"update":[{"op":"if","args":[{"op":"and","args":[
                    {"op":"button_pressed","args":[2]},{"op":"is_grounded","args":[3]}]}],"body":[
                    {"op":"set_velocity","args":[3,{"op":"joystick_x","args":[1]},
                        {"op":"number","args":[8]},{"op":"joystick_y","args":[1]}]}]}]}
                """).getAsJsonObject();
        check(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(ast)).equals(ast),
                "composed user-authored conditions and axis reporters round-trip");
        var wrongType = JsonParser.parseString(ast.toString().replace("joystick_x", "button_pressed")).getAsJsonObject();
        expectRejected(() -> Game3DBlockAstCodec.decode(wrongType));
        for (String op : List.of("bind_joystick", "bind_jump")) {
            var legacy = JsonParser.parseString("{\"start\":[{\"op\":\"" + op + "\",\"args\":[3]}]}").getAsJsonObject();
            check(Game3DBlockAstCodec.encode(Game3DBlockAstCodec.decode(legacy)).equals(legacy),
                    "legacy authoring data not silently lost");
        }
        System.out.println("PASS: typed HUD/physics primitives compose; retired opcodes remain parseable only.");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void expectRejected(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Wrong reporter type accepted");
    }
}
