package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;

public final class Game3DNativeHudWidgetsSmoke {
    public static void main(String[] args) {
        var scene = new Game3DNativeDocument();
        var empty = scene.snapshot();
        empty.add("objects", new com.google.gson.JsonArray());
        check(scene.load(empty), "open empty scene");
        int button = scene.insert("hud_button", 8, 2, -4);
        int joystick = scene.insert("hud_joystick", -7, 3, 1);
        check(button > 0 && joystick > button, "distinct stable HUD IDs");
        var buttonNode = scene.getObject(button);
        check("Botão".equals(buttonNode.get("name").getAsString()), "localized button default");
        check("[0.0,0.0,0.0]".equals(buttonNode.get("position").toString()), "HUD ignores world position");
        check(scene.insert("hud_button", 0, 0, 0) == 0 && scene.duplicate(joystick) == 0, "one of each");
        check(scene.rename(button, "Interagir"), "rename HUD");
        var visibility = new JsonObject();
        visibility.addProperty("visible", false);
        check(scene.updateObject(joystick, visibility), "edit HUD visibility");
        int block = scene.insert("cube", 1, 0, 1);
        var parent = new JsonObject();
        parent.addProperty("parent_id", block);
        check(!scene.updateObject(button, parent), "HUD cannot become a child");
        parent.addProperty("parent_id", joystick);
        check(!scene.updateObject(block, parent), "HUD cannot become a parent");
        check(!scene.setScale(button, 2, 1, 1, false), "no HUD world scale");
        var restored = new Game3DNativeDocument();
        check(restored.load(scene.snapshot()) && "Interagir".equals(restored.getObject(button).get("name").getAsString())
                && !restored.getObject(joystick).get("visible").getAsBoolean(), "persistence");
        check(scene.delete(button) && scene.insert("hud_button", 0, 0, 0) > block, "deleted HUD IDs not reused");
        System.out.println("PASS: native HUD placement, updates, uniqueness and stable IDs");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
