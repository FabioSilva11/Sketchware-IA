package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;

/** Builds the real ZIP for a world without a floor and a world with an authored plane. */
public final class Game3DAuthoredFloorExportSmoke {
    public static void main(String[] args) throws Exception {
        Path zip = Path.of(args[0]);
        Path assets = Path.of(args[1]);
        var doc = new Game3DNativeDocument();
        if (!doc.load(JsonParser.parseString("""
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{"start":[],"goal":[]}}
                """).getAsJsonObject())) throw new AssertionError("blank scene");
        var collection = new Game3DSceneCollection();
        if (!collection.fromSingle("Sem piso", doc) || collection.duplicate(1, "Plano criado") != 2) {
            throw new AssertionError("create two scenes");
        }
        int floor = doc.insert("plane", 0, -2, 0);
        if (floor <= 0 || !doc.transform(floor, new double[]{0, -2, 0}, new double[]{0, 0, 0},
                new double[]{4, 1, 4}) || !collection.replaceScene(2, doc.snapshot())) {
            throw new AssertionError("save the authored floor only in scene 2");
        }
        GodotSceneCollectionArchive.write(zip, collection,
                path -> Files.newInputStream(assets.resolve(path)), null, null);
        System.out.println("PASS: Java exports one empty scene and one scene with the authored floor.");
    }
}
