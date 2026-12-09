package pro.sketchware.activities.game3d;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipFile;

public final class Game3DMathOperatorsSmoke {
    public static void main(String[] args) throws Exception {
        var expected = JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject();
        var workspace = Game3DBlockAstCodec.decode(expected);
        var roundtrip = Game3DBlockAstCodec.encode(workspace);
        if (!roundtrip.equals(expected)) throw new AssertionError("native AST math roundtrip");
        for (String op : new String[] { "absolute", "minimum", "maximum", "remainder",
                "less_or_equal", "greater_or_equal", "not_equal" }) {
            var def = Game3DBlockCatalog.find(op);
            if (def == null || workspace.blocks().stream().noneMatch(block -> block.opCode().equals(op))) {
                throw new AssertionError("missing native definition or roundtrip: " + op);
            }
        }
        var malformed = expected.deepCopy();
        var condition = malformed.getAsJsonArray("start").get(0).getAsJsonObject()
                .getAsJsonArray("args").get(0).getAsJsonObject().getAsJsonArray("args")
                .get(0).getAsJsonObject();
        condition.getAsJsonArray("args").set(0, JsonParser.parseString("{\"op\":\"boolean\",\"args\":[true]}"));
        boolean rejected = false;
        try { Game3DBlockAstCodec.decode(malformed); }
        catch (IllegalArgumentException expectedRejection) { rejected = true; }
        if (!rejected) throw new AssertionError("math comparison accepted boolean operand");
        Path destination = Path.of(args[1]);
        if (args.length == 4) {
            var doc = new Game3DNativeDocument();
            if (!doc.setProgram(roundtrip)) throw new AssertionError("scene validator rejected math blocks");
            var reopened = new Game3DNativeDocument();
            if (!reopened.load(JsonParser.parseString(doc.snapshot().toString()).getAsJsonObject())
                    || !reopened.getProgram().equals(roundtrip)) throw new AssertionError("reopen discarded math blocks");
            var collection = new Game3DSceneCollection();
            if (!collection.fromSingle("Matemática", reopened)) throw new AssertionError("collection rejected math blocks");
            Path archive = Path.of(args[2]), assets = Path.of(args[3]);
            GodotSceneCollectionArchive.write(archive, collection, name -> Files.newInputStream(assets.resolve(name)));
            try (var zip = new ZipFile(archive.toFile());
                 var json = new InputStreamReader(zip.getInputStream(zip.getEntry(
                         GodotSceneCollectionArchive.COLLECTION_ENTRY)), StandardCharsets.UTF_8)) {
                var exported = JsonParser.parseReader(json).getAsJsonObject();
                if (!exported.equals(collection.snapshot())) throw new AssertionError("export lost scene or blocks");
                var exportedProgram = exported.getAsJsonArray("scenes").get(0).getAsJsonObject()
                        .getAsJsonObject("document").getAsJsonObject("program");
                Files.writeString(destination, exportedProgram.toString());
            }
        } else Files.writeString(destination, roundtrip.toString());
        System.out.println("PASS: all seven native math blocks survived a typed AST roundtrip"
                + (args.length == 4 ? ", scene validation/reopen and real Godot ZIP export" : ""));
    }
}
