package pro.sketchware.activities.game3d;

public final class Game3DHudGeometrySmoke {
    public static void main(String[] args) {
        var box = new Game3DNativeHudGeometry.Box(120, 160, 460, 180);
        check(box.contains(120, 160) && !box.contains(580, 160), "hit test uses half-open edges");
        var moved = box.movedBy(1000, -900);
        check(moved.x() == 540 && moved.y() == 0 && moved.width() == 460 && moved.height() == 180,
                "drag cannot push either edge off screen");
        check(Game3DNativeHudGeometry.units(150f, 600) == 250
                && Game3DNativeHudGeometry.units(100f, 400) == 250, "same fraction after resize");
        check(Math.abs(Game3DNativeHudGeometry.pixels(250, 600) - 150f) < 0.01,
                "normalized size converts to real pixels");
        System.out.println("PASS: normalized native HUD geometry");
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
