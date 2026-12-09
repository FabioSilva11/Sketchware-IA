package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;

public final class Game3DResizeEditSmoke {
    public static void main(String[] args) {
        var doc = new Game3DNativeDocument();
        var start = doc.getObject(1);
        for (String invalid : new String[]{"[0,1,1]", "[1,101,1]", "[1,1,1e309]", "[\"1\",2,1]", "[1,2,1] false"}) {
            require(!Game3DNativeMoveEdit.applyScale(doc, 1, invalid), "invalid scale accepted: " + invalid);
        }
        require(!doc.canUndo(), "invalid input altered history");
        require(Game3DNativeMoveEdit.applyScale(doc, 1, "[1,1.75,1]"), "valid native resize");
        var result = doc.getObject(1);
        require(result.get("position").equals(start.get("position")) && result.get("rotation").equals(start.get("rotation")), "transform changed more than scale");
        require(result.getAsJsonArray("scale").get(1).getAsDouble() == 1.75, "resize not applied");
        require(doc.undo() && doc.getObject(1).equals(start) && !doc.canUndo(), "resize should make one Undo step");
        require(doc.redo() && doc.getObject(1).equals(result), "redo should restore size");
        JsonObject lock = new JsonObject();
        lock.addProperty("locked", true);
        require(doc.updateObject(1, lock) && !Game3DNativeMoveEdit.applyScale(doc, 1, "[2,2,2]"), "locked model resized");
        System.out.println("PASS: native resize rejects invalid dimensions and locked objects; only scale changes in one Undo step");
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
