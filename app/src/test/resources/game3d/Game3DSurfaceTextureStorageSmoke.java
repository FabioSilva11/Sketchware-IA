package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Check authoring, restore, and ZIP asset references using actual content-addressed images. */
public final class Game3DSurfaceTextureStorageSmoke {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]), assets = Path.of(args[1]);
        byte[] png = image("png");
        byte[] jpg = image("jpg");
        var store = new Game3DHudImageAssets(out, (bytes, format, expected) -> {
            byte[] encoded = new byte[bytes.remaining()];
            bytes.get(encoded);
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
            return decoded == null ? null : new Game3DHudImageAssets.Dimensions(decoded.getWidth(), decoded.getHeight());
        });
        var grass = store.importSurfaceTexture(new ByteArrayInputStream(png));
        var stone = store.importSurfaceTexture(new ByteArrayInputStream(jpg));
        byte[] webp = Base64.getDecoder().decode("UklGRhwAAABXRUJQVlA4TA8AAAAvB8ABAAcQ/Y/+ByKi/wEA");
        Path probe = Files.createDirectory(out.resolve("format-probe"));
        // Java ImageIO has no stock WebP codec; structural validation still checks these real bytes.
        var probeStore = new Game3DHudImageAssets(probe, (content, format, expected) -> expected);
        try {
            probeStore.importSurfaceTexture(new ByteArrayInputStream(webp));
            throw new AssertionError("a real WebP cannot be imported as a surface texture");
        } catch (IOException expected) {
            check(Files.notExists(probe.resolve(Game3DHudImageAssets.DIRECTORY)), "rejected surface format creates no vault");
        }
        check(probeStore.importImage(new ByteArrayInputStream(webp)).format() == Game3DHudImageAssets.Format.WEBP,
                "existing HUD WebP support is unchanged");
        var doc = blank();
        int terrain = doc.insert("terrain", 1, 0, 2);
        int wall = doc.insert("cube", 4, 1, -1);
        int hud = doc.insertHudImage(grass, 600, 700);
        check(terrain > 0 && wall > 0 && hud > 0, "place terrain, wall, existing HUD image");
        var untextured = doc.snapshot();
        check(doc.setSurfaceTexture(terrain, grass.id(), "png"), "apply PNG to terrain");
        check(doc.getObject(terrain).getAsJsonObject("surface_texture").equals(reference(grass)), "persist the exact texture digest");
        check(doc.getObject(terrain).get("terrain").equals(object(untextured, terrain).get("terrain")), "leave relief unchanged");
        check(doc.undo() && doc.snapshot().equals(untextured), "texture edit is undoable");
        check(doc.redo(), "redo applies texture again");
        check(!doc.setSurfaceTexture(hud, grass.id(), "png"), "HUD does not support 3D surface texture");
        check(doc.setSurfaceTexture(wall, stone.id(), "jpg"), "apply JPEG to cube wall");
        var textured = doc.snapshot();
        check(doc.setSurfaceTexture(wall, grass.id(), "png") && doc.undo() && doc.snapshot().equals(textured),
                "replacing one texture does not affect the terrain or HUD using the same asset");
        check(doc.clearSurfaceTexture(wall) && !doc.getObject(wall).has("surface_texture")
                && doc.undo() && doc.snapshot().equals(textured), "clear restores base material and can be undone");
        var lock = new JsonObject();
        lock.addProperty("locked", true);
        check(doc.updateObject(wall, lock), "lock wall");
        check(!doc.clearSurfaceTexture(wall) && !doc.setSurfaceTexture(wall, grass.id(), "png"),
                "locked object cannot be textured");
        check(doc.undo() && doc.snapshot().equals(textured), "failed locked changes make no history entries");
        check(doc.load(textured), "authoritative schema accepts texture refs on terrain and wall");
        for (String malformed : new String[]{
                "null", "[]", "{}", "{\"asset_id\":\"../../foo\",\"format\":\"png\"}",
                "{\"asset_id\":\"" + grass.id() + "\",\"format\":\"webp\"}",
                "{\"asset_id\":\"" + grass.id() + "\",\"format\":\"png\",\"uri\":\"/tmp/a.png\"}"
        }) {
            var bad = textured.deepCopy();
            object(bad, terrain).add("surface_texture", JsonParser.parseString(malformed));
            check(!doc.load(bad) && doc.snapshot().equals(textured), "reject unsafe texture refs atomically");
        }
        var invalidShape = textured.deepCopy();
        object(invalidShape, hud).add("surface_texture", reference(grass));
        check(!doc.load(invalidShape), "reject textures on a HUD layout");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Vale com texturas", doc), "author first scene");
        int second = collection.create("Parede de pedra");
        var other = blank();
        int otherWall = other.insert("cube", 1, 1, 1);
        var secondDoc = other.snapshot();
        object(secondDoc, otherWall).add("surface_texture", reference(stone));
        check(collection.replaceScene(second, secondDoc), "accept texture references in second scene");
        Path json = out.resolve("textures-collection.json");
        check(collection.save(json), "save exact textured collection");
        var reopened = new Game3DSceneCollection();
        check(reopened.open(json) && reopened.snapshot().equals(collection.snapshot()), "reopen texture refs in all scenes");
        var authored = GameSourceProject3d.fromCollection(reopened.snapshot());
        authored.writeSource(second, "start", "move(" + otherWall + ", 0, 0, 0);");
        Path withSource = out.resolve("textures-authoring.json");
        authored.save(withSource);
        var runtime = new Game3DSceneCollection();
        check(runtime.load(GameSourceProject3d.open(withSource).runtimeCollection()),
                "project reopens and compiles normal runtime export pathway");
        check(object(runtime.readScene(second), otherWall).get("surface_texture").equals(reference(stone)),
                "runtime projection preserves texture start-scene references");
        var zip = out.resolve("surface-textures.zip");
        GodotProjectArchive.AssetSource source = name -> Files.newInputStream(assets.resolve(name));
        GodotSceneCollectionArchive.write(zip, runtime, source, out, out, store);
        try (var archived = new ZipFile(zip.toFile())) {
            String prefix = Game3DHudImageAssets.DIRECTORY + "/";
            equalImage(archived, prefix + grass.id() + ".png", png);
            equalImage(archived, prefix + stone.id() + ".jpg", jpg);
            check(archived.stream().filter(entry -> entry.getName().startsWith(prefix)).count() == 2,
                    "duplicate scene references and HUD references deduplicate");
        }
        byte[] stable = Files.readAllBytes(zip);
        Files.write(out.resolve(Game3DHudImageAssets.DIRECTORY).resolve(stone.id() + ".image"), png);
        try {
            GodotSceneCollectionArchive.write(zip, runtime, source, out, out, store);
            throw new AssertionError("corrupted texture should not create an invalid ZIP");
        } catch (IOException expected) {
            check(Arrays.equals(stable, Files.readAllBytes(zip)), "failed replacement preserves previous export");
        }
        checkPixelBudget(out, source);
        System.out.println("PASS: terrain/wall schema, strict refs, image budgets, persisted multi-scene collections and verified image ZIPs.");
    }

    private static void checkPixelBudget(Path out, GodotProjectArchive.AssetSource source) throws Exception {
        Path base = Files.createDirectory(out.resolve("pixel-budget"));
        // Real, structurally valid PNGs with distinct colors. Use a stub decoder here;
        // the small end-to-end fixtures above exercise full ImageIO decoding.
        var store = new Game3DHudImageAssets(base, (bytes, format, expected) -> expected);
        var doc = blank();
        var textures = new Game3DHudImageAssets.Asset[5];
        var ids = new int[5];
        for (int i = 0; i < 5; i++) {
            var img = new BufferedImage(2048, 1024, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, i + 1);
            var buf = new ByteArrayOutputStream();
            check(ImageIO.write(img, "png", buf), "encode large PNG");
            textures[i] = store.importSurfaceTexture(new ByteArrayInputStream(buf.toByteArray()));
            ids[i] = doc.insert("cube", i, 0, 0);
            if (i < 4) {
                check(store.surfaceTextureFits(doc.snapshot(), ids[i], textures[i]), "four 2MP images fit");
                check(doc.setSurfaceTexture(ids[i], textures[i].id(), "png"), "set initial large texture");
            }
        }
        check(doc.insertHudImage(textures[0], 600, 700) > 0, "existing HUD can share first image");
        check(store.surfaceTextureFits(doc.snapshot(), ids[4], textures[1]), "shared image digest does not increase pixels");
        check(store.surfaceTextureFits(doc.snapshot(), ids[1], textures[4]), "replacement removes old unshared reference");
        check(!store.surfaceTextureFits(doc.snapshot(), ids[0], textures[4]), "old image used by HUD must still count");
        check(!store.surfaceTextureFits(doc.snapshot(), ids[4], textures[4]), "fifth distinct 2MP asset rejected");
        check(doc.setSurfaceTexture(ids[4], textures[4].id(), "png"), "simulate scene loaded with excessive assets");
        var project = new Game3DSceneCollection();
        check(project.fromSingle("Above budget", doc), "visual schema remains valid, bytes budget checked before export");
        var zip = base.resolve("existing.zip");
        Files.writeString(zip, "prior export");
        try {
            GodotSceneCollectionArchive.write(zip, project, source, base, base, store);
            throw new AssertionError("export exceeds preview pixel budget");
        } catch (IOException expected) {
            check(Files.readString(zip).equals("prior export"), "failed pixel-budget check preserves prior output");
        }
    }

    private static Game3DNativeDocument blank() {
        var doc = new Game3DNativeDocument();
        check(doc.load(JsonParser.parseString("{\"version\":4,\"next_id\":1,\"objects\":[],\"goal\":null,\"scripts\":{}}").getAsJsonObject()), "blank v4");
        return doc;
    }

    private static JsonObject object(JsonObject doc, int id) {
        return doc.getAsJsonArray("objects").asList().stream().map(it -> it.getAsJsonObject())
                .filter(it -> it.get("id").getAsInt() == id).findFirst().orElseThrow();
    }

    private static JsonObject reference(Game3DHudImageAssets.Asset asset) {
        var ref = new JsonObject();
        ref.addProperty("asset_id", asset.id());
        ref.addProperty("format", asset.format().extension);
        return ref;
    }

    private static byte[] image(String format) throws IOException {
        var rgb = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) rgb.setRGB(x, y, (x + y) % 2 == 0 ? Color.ORANGE.getRGB() : Color.BLUE.getRGB());
        var bytes = new ByteArrayOutputStream();
        check(ImageIO.write(rgb, format, bytes), "encode test image " + format);
        return bytes.toByteArray();
    }

    private static void equalImage(ZipFile zip, String name, byte[] bytes) throws IOException {
        var entry = zip.getEntry(name);
        check(entry != null, "archive bundles " + name);
        try (var content = zip.getInputStream(entry)) {
            check(Arrays.equals(bytes, content.readAllBytes()), "archive uses original verified bytes");
        }
    }

    private static void check(boolean passes, String requirement) {
        if (!passes) throw new AssertionError(requirement);
    }
}
