package pro.sketchware.activities.game3d;

final class Game3DNativeHudGeometry {
    static final int FULL = 1000;
    private Game3DNativeHudGeometry() {}

    static int units(float coordinate, int extent) {
        return extent <= 0 || !Float.isFinite(coordinate) ? 0 : Math.round(coordinate * FULL / extent);
    }

    static float pixels(int units, int extent) {
        return units * (extent / (float) FULL);
    }

    record Box(int x, int y, int width, int height) {
        boolean contains(int px, int py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }

        Box movedBy(int dx, int dy) {
            return new Box(clamp((long) x + dx, FULL - width), clamp((long) y + dy, FULL - height), width, height);
        }
    }

    private static int clamp(long value, int max) {
        return (int) Math.max(0, Math.min(max, value));
    }
}
