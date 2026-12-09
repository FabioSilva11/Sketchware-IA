package pro.sketchware.activities.game3d;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.BOOLEAN_EXPRESSION;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.BOOLEAN_LITERAL;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.NUMBER_EXPRESSION;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.NUMBER_LITERAL;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.OBJECT_ID;
import static pro.sketchware.activities.game3d.Game3DBlockCatalog.ArgumentKind.VARIABLE_NAME;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class Game3DBlockCatalogTest {
    @Test
    public void registersExactlyTheNative3dSlice() {
        Set<String> ids = new HashSet<>();
        for (var category : Game3DBlockCatalog.categories()) {
            for (var block : category.blocks()) {
                assertTrue(ids.add(block.op()));
                assertEquals(category.id(), block.categoryId());
                assertEquals(category.color(), block.color());
                assertTrue(block.matchesNativeSpec());
                assertEquals(block.arity(), block.nativeDefaults().size());
            }
        }
        assertEquals(Set.of("number", "get_x", "get_y", "get_z", "get_var", "add", "boolean",
                "less_than", "set_xyz", "move_xyz", "set_var", "if", "repeat",
                "subtract", "multiply", "divide", "greater_than", "equal", "and", "or", "not",
                "add_source", "joystick_x", "joystick_y", "button_pressed", "set_velocity",
                "get_velocity_x", "get_velocity_y", "get_velocity_z", "is_grounded", "set_hud_text", "set_hud_bar",
                "absolute", "minimum", "maximum", "remainder", "less_or_equal", "greater_or_equal", "not_equal",
                "play_character_animation", "stop_character_animation", "set_active_camera",
                "set_camera_target", "clear_camera_target", "switch_scene"), ids);
        assertNull(Game3DBlockCatalog.find("setPos"));
        assertNull(Game3DBlockCatalog.find("start"));
        assertNull(Game3DBlockCatalog.find(null));
        assertNotNull(Game3DBlockCatalog.findEvent("start"));
        assertNotNull(Game3DBlockCatalog.findEvent("update"));
        assertEquals(List.of("start", "update", "button_press", "trigger_enter", "trigger_exit"),
                Game3DBlockCatalog.events().stream().map(Game3DBlockCatalog.EventDef::id).toList());
        assertNull(Game3DBlockCatalog.findEvent("repeat"));
    }

    @Test
    public void cameraPaletteUsesEmptyLiteralSocketsWithoutAutoBinding() {
        var camera = Game3DBlockCatalog.categories().stream()
                .filter(category -> "camera".equals(category.id())).findFirst().orElseThrow();
        assertEquals("Câmera", camera.title());
        assertEquals(List.of("set_active_camera", "set_camera_target", "clear_camera_target"),
                camera.blocks().stream().map(Game3DBlockCatalog.BlockDef::op).toList());
        for (var block : camera.blocks()) {
            assertEquals(" ", block.nativeType());
            assertEquals(0, block.bodyCount());
            boolean target = "set_camera_target".equals(block.op());
            assertEquals(target ? List.of(OBJECT_ID, OBJECT_ID) : List.of(OBJECT_ID), block.arguments());
            assertEquals(target ? List.of("", "") : List.of(""), block.nativeDefaults());
        }
    }

    @Test
    public void sceneCategoryAppearsOnlyInUserOrWorldTriggeredEvents() {
        for (String lane : List.of("start", "update", "button_press", "trigger_enter", "trigger_exit")) {
            assertEquals(!lane.equals("start") && !lane.equals("update"),
                    Game3DBlockCatalog.categoriesForEvent(lane).stream().anyMatch(category -> "scene".equals(category.id())));
        }
        var arg = Game3DBlockCatalog.find("switch_scene").arguments().get(0);
        assertEquals(Game3DBlockCatalog.ArgumentKind.SCENE_ID, arg);
        assertEquals("", arg.nativeDefault());
        assertFalse(arg.acceptsReporter(Game3DBlockCatalog.ResultKind.NUMBER));
    }

    @Test
    public void distinguishesEditableLiteralsFromReporterSocketsAndSubstacks() {
        var set = Game3DBlockCatalog.find("set_xyz");
        assertTrue(set.accepts(List.of(OBJECT_ID, NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION), 0));
        assertFalse(set.accepts(List.of(OBJECT_ID, NUMBER_EXPRESSION, BOOLEAN_EXPRESSION, NUMBER_EXPRESSION), 0));
        assertFalse(set.accepts(List.of(NUMBER_EXPRESSION, NUMBER_EXPRESSION), 0));
        assertFalse(set.accepts(List.of(OBJECT_ID, NUMBER_EXPRESSION, NUMBER_EXPRESSION, NUMBER_EXPRESSION), 1));
        var branch = Game3DBlockCatalog.find("if");
        assertTrue(branch.accepts(List.of(BOOLEAN_EXPRESSION), 1));
        assertFalse(branch.accepts(List.of(BOOLEAN_EXPRESSION), 0));
        assertEquals("c", branch.nativeType());
        assertEquals("%b", branch.arguments().get(0).nativeToken());
        assertEquals("d", Game3DBlockCatalog.find("number").nativeType());
        assertEquals("b", Game3DBlockCatalog.find("less_than").nativeType());
        assertEquals(" ", Game3DBlockCatalog.find("set_var").nativeType());
        assertTrue(NUMBER_EXPRESSION.acceptsReporter(Game3DBlockCatalog.find("add").result()));
        assertFalse(BOOLEAN_EXPRESSION.acceptsReporter(Game3DBlockCatalog.find("add").result()));
        assertFalse(NUMBER_LITERAL.acceptsReporter(Game3DBlockCatalog.find("add").result()));
        assertFalse(NUMBER_EXPRESSION.acceptsReporter(set.result()));
    }

    @Test
    public void validatesNativeLiteralInputsOnly() {
        assertTrue(NUMBER_LITERAL.acceptsNativeLiteral("-3.25"));
        assertTrue(NUMBER_EXPRESSION.acceptsNativeLiteral("1e-3"));
        assertFalse(NUMBER_LITERAL.acceptsNativeLiteral("1000000.01"));
        assertTrue(OBJECT_ID.acceptsNativeLiteral("2147483647"));
        assertFalse(OBJECT_ID.acceptsNativeLiteral("2147483648"));
        assertFalse(OBJECT_ID.acceptsNativeLiteral("0"));
        assertFalse(OBJECT_ID.acceptsReporter(Game3DBlockCatalog.ResultKind.NUMBER));
        assertFalse(NUMBER_LITERAL.acceptsNativeLiteral("NaN"));
        assertFalse(NUMBER_LITERAL.acceptsNativeLiteral("Infinity"));
        assertFalse(NUMBER_LITERAL.acceptsNativeLiteral("2 + 3"));
        assertFalse(NUMBER_LITERAL.acceptsNativeLiteral("0x1.0p10"));
        assertTrue(BOOLEAN_LITERAL.acceptsNativeLiteral("true"));
        assertFalse(BOOLEAN_LITERAL.acceptsNativeLiteral("1"));
        assertFalse(BOOLEAN_EXPRESSION.acceptsNativeLiteral(""));
        assertTrue(VARIABLE_NAME.acceptsNativeLiteral("velocidade_2"));
        assertFalse(VARIABLE_NAME.acceptsNativeLiteral("@10"));
        assertFalse(VARIABLE_NAME.acceptsNativeLiteral("a b"));
        assertFalse(VARIABLE_NAME.acceptsNativeLiteral("x".repeat(100)));
        assertFalse(VARIABLE_NAME.acceptsNativeLiteral(null));
    }

    @Test
    public void doesNotExposeMutableCatalogLists() {
        assertThrows(UnsupportedOperationException.class, () -> Game3DBlockCatalog.categories().clear());
        assertThrows(UnsupportedOperationException.class, () -> Game3DBlockCatalog.categories().get(0).blocks().clear());
        assertThrows(UnsupportedOperationException.class, () -> Game3DBlockCatalog.find("set_xyz").arguments().clear());
        assertThrows(UnsupportedOperationException.class, () -> Game3DBlockCatalog.events().clear());
    }
}
