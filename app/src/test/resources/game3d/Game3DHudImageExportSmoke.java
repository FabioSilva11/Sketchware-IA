package pro.sketchware.activities.game3d;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

public final class Game3DHudImageExportSmoke {
    public static void main(String[] args) throws Exception {
        var out = Path.of(args[0]);
        var project = Files.createTempDirectory(out, "image-project");
        var store = new Game3DHudImageAssets(project, (bytes, format, expected) -> {
            byte[] file = new byte[bytes.remaining()];
            bytes.get(file);
            var image = ImageIO.read(new ByteArrayInputStream(file));
            if (image == null) throw new IOException("no image");
            return new Game3DHudImageAssets.Dimensions(image.getWidth(), image.getHeight());
        });
        var source = new BufferedImage(5, 3, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < source.getWidth(); x++) {
            for (int y = 0; y < source.getHeight(); y++) source.setRGB(x, y, 0x8866CC33);
        }
        var png = new ByteArrayOutputStream();
        check(ImageIO.write(source, "png", png), "PNG source");
        var asset = store.importImage(new ByteArrayInputStream(png.toByteArray()));
        var doc = new Game3DNativeDocument();
        var empty = com.google.gson.JsonParser.parseString("{\"version\":4,\"next_id\":1,\"objects\":[],\"goal\":null,\"scripts\":{}}").getAsJsonObject();
        check(doc.load(empty), "fresh scene");
        int image = doc.insertHudImage(asset, 125, 250);
        check(image == 1, "user places the imported image");
        var reopened = new Game3DNativeDocument();
        check(reopened.load(com.google.gson.JsonParser.parseString(doc.snapshot().toString()).getAsJsonObject())
                && reopened.getObject(image).getAsJsonObject("hud_image").get("asset_id").getAsString().equals(asset.id()),
                "reopening preserves the asset identifier");
        var broken = doc.snapshot();
        broken.getAsJsonArray("objects").get(0).getAsJsonObject().getAsJsonObject("hud_image").addProperty("format", "../bad");
        check(!reopened.load(broken), "invalid image suffix is not a route to a path");
        var collection = new Game3DSceneCollection();
        check(collection.fromSingle("Imagem HUD", reopened), "valid collection");
        var stage = Files.createTempDirectory(out, "image-stage");
        var zip = out.resolve("hud-image.zip");
        GodotSceneCollectionArchive.write(zip, collection, p -> Files.newInputStream(Path.of(args[1]).resolve(p)),
                project, stage, store);
        try (var packed = new ZipFile(zip.toFile())) {
            var imageEntry = packed.getEntry("game3d-hud-images/" + asset.id() + ".png");
            check(imageEntry != null, "portable image entry");
            try (var bytes = packed.getInputStream(imageEntry)) {
                check(Arrays.equals(bytes.readAllBytes(), png.toByteArray()), "portable image bytes match digest");
            }
        }
        Files.delete(project.resolve(Game3DHudImageAssets.DIRECTORY).resolve(asset.id() + ".image"));
        byte[] archive = Files.readAllBytes(zip);
        try {
            GodotSceneCollectionArchive.write(zip, collection, p -> Files.newInputStream(Path.of(args[1]).resolve(p)),
                    project, stage, store);
            throw new AssertionError("archive cannot be produced from a missing asset");
        } catch (IOException expected) {
            check(Arrays.equals(archive, Files.readAllBytes(zip)), "failed staging preserves prior export");
        }
        System.out.println("PASS: Java manual image placement, schema, exact portable byte copy and missing-image export failure.");
    }

    private static void check(boolean ok, String error) {
        if (!ok) throw new AssertionError(error);
    }
}
