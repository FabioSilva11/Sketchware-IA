package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

public final class Game3DCharacterVisualArchiveSmoke {
    public static void main(String[] args) throws Exception {
        Path work = Path.of(args[0]), androidAssets = Path.of(args[1]), glb = Path.of(args[2]);
        Path project = Files.createTempDirectory(work, "character-assets");
        var vault = new Game3DCharacterAssets(project);
        final Game3DCharacterAssets.Asset boneco;
        try (var source = Files.newInputStream(glb)) { boneco = vault.importGlb(source); }
        var doc = new Game3DNativeDocument();
        var empty = JsonParser.parseString("""
                {"version":4,"next_id":1,"objects":[],"goal":null,"scripts":{}}
                """).getAsJsonObject();
        check(doc.load(empty), "fresh scene");
        int id = doc.insert("character", -1, 2, 3);
        int box = doc.insert("cube", 0, 0, 0);
        check(id == 1 && box == 2 && doc.setCharacterControls(id, 2.5, 5.5), "authored actor and collider");
        var plain = doc.snapshot();
        check(!doc.setCharacterVisual(box, boneco)
                && plain.equals(doc.snapshot()), "reject visual on wrong target");
        check(doc.setCharacterVisual(id, boneco), "associate only the visual");
        var withClip = doc.snapshot();
        var visual = doc.getObject(id).getAsJsonObject("character_visual");
        check(visual.get("asset_id").getAsString().equals(boneco.id()) && !visual.has("clip"),
                "visual never carries selected clip");
        check(doc.countShape("character") == 1 && doc.getProgram().isEmpty() && doc.getObject(id).has("character_controls"),
                "unchanged actor ID, untouched controls/logic");
        check(doc.undo() && doc.snapshot().equals(plain) && doc.redo() && doc.snapshot().equals(withClip), "one undoable visual edit");
        var mistaken = withClip.deepCopy();
        mistaken.getAsJsonArray("objects").get(1).getAsJsonObject().add("character_visual", visual);
        check(!doc.load(mistaken), "not a property of cubes");
        mistaken = withClip.deepCopy();
        mistaken.getAsJsonArray("objects").get(0).getAsJsonObject().getAsJsonObject("character_visual")
                .addProperty("clip", "../Andar");
        check(!doc.load(mistaken) && doc.snapshot().equals(withClip), "unsafe clip name cannot alter an open scene");
        var locked = new JsonObject();
        locked.addProperty("locked", true);
        check(doc.updateObject(id, locked) && !doc.clearCharacterVisual(id) && doc.undo(), "respect the editing lock");
        check(doc.clearCharacterVisual(id) && doc.snapshot().equals(plain) && doc.undo(), "clear restores capsule without changing actor");
        var saved = work.resolve("scene.json");
        var reopened = new Game3DNativeDocument();
        check(doc.save(saved) && reopened.open(saved) && reopened.snapshot().equals(withClip), "save/open exact character reference");
        var bundle = work.resolve("animated-character.zip");
        var collection = new Game3DSceneCollection();
        check(reopened.setProgram(animation(id, "Andar")) && collection.fromSingle("Personagem animado", reopened),
                "manually authored animation block");
        int second = collection.create("Outra animação");
        check(second > 0 && reopened.setProgram(animation(id, "Parado"))
                && collection.replaceScene(second, reopened.snapshot()), "same asset can have another clip in another scene");
        GodotProjectArchive.AssetSource resources = name -> Files.newInputStream(androidAssets.resolve(name));
        GodotSceneCollectionArchive.write(bundle, collection, resources, project, work);
        try (var zip = new ZipFile(bundle.toFile())) {
            var member = zip.getEntry(Game3DCharacterAssets.DIRECTORY + "/" + boneco.id() + ".glb");
            check(member != null && zip.getEntry("game3d/glb_character_loader.gd") != null, "GLB and loader are portable");
            check(zip.stream().filter(entry -> entry.getName().startsWith(Game3DCharacterAssets.DIRECTORY + "/")).count() == 1,
                    "multiple explicit clips on the same hash are deduplicated");
            try (var input = zip.getInputStream(member)) {
                check(Arrays.equals(Files.readAllBytes(glb), input.readAllBytes()), "archived bytes match validated SHA-256");
            }
        }
        byte[] previous = Files.readAllBytes(bundle);
        var impostor = withClip.deepCopy();
        impostor.add("program", animation(id, "Ausente"));
        check(reopened.load(impostor) && collection.fromSingle("Cena", reopened), "schema only checks syntax of clips");
        final Game3DSceneCollection copy = collection;
        rejects(() -> GodotSceneCollectionArchive.write(bundle, copy, resources, project, work), "content must include authored clip");
        check(Arrays.equals(previous, Files.readAllBytes(bundle)), "failed export preserves prior ZIP");
        check(reopened.load(withClip) && collection.fromSingle("Cena", reopened), "restore valid convention");
        var blob = project.resolve(Game3DCharacterAssets.DIRECTORY).resolve(boneco.id() + ".glb");
        var corrupt = Files.readAllBytes(blob);
        corrupt[corrupt.length - 1] ^= 1;
        Files.write(blob, corrupt);
        rejects(() -> GodotSceneCollectionArchive.write(bundle, copy, resources, project, work), "asset digest rejected");
        check(Game3DCharacterAssets.renderBytes(vault, boneco.id()).length == 0, "preview bridge also rejects corrupt bytes");
        Files.delete(blob);
        rejects(() -> GodotSceneCollectionArchive.write(bundle, copy, resources, project, work), "asset missing");
        rejects(() -> GodotSceneCollectionArchive.write(bundle, copy, resources), "pathless archive cannot export a reference");
        check(Arrays.equals(previous, Files.readAllBytes(bundle)), "missing asset also preserves prior ZIP");
        System.out.println("PASS: Java character assignment, clip allowlist, undo, document reopen, exact ZIP and preservation on failure.");
    }

    private static JsonObject animation(int id, String clip) {
        var args = new com.google.gson.JsonArray();
        args.add(id);
        args.add(clip);
        var block = new JsonObject();
        block.addProperty("op", "play_character_animation");
        block.add("args", args);
        var event = new com.google.gson.JsonArray();
        event.add(block);
        var program = new JsonObject();
        program.add("button_press", event);
        return program;
    }

    private interface Action { void run() throws Exception; }
    private static void rejects(Action work, String label) throws Exception {
        try { work.run(); } catch (IOException expected) { return; }
        throw new AssertionError(label);
    }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
