package pro.sketchware.activities.game3d;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import javax.imageio.ImageIO;

public final class Game3DHudImageAssetsSmoke {
    public static void main(String[] args) throws Exception {
        Path project = Files.createTempDirectory("sk-hud-images-");
        byte[] png = encoded("png", 3, 2);
        byte[] jpeg = encoded("jpeg", 3, 2);
        byte[] webp = Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvAkAAEAdQnnpUq2SBiOh/AAA=");
        byte[] lossy = Base64.getDecoder().decode("UklGRjQAAABXRUJQVlA4ICgAAACQAQCdASoDAAIAAUAmJQBOl0AAjNAA/vhff9REQUksP0KNlEvmAAAA");
        byte[] alpha = Base64.getDecoder().decode("UklGRlYAAABXRUJQVlA4WAoAAAAQAAAAAgAAAQAAQUxQSAcAAAAAZGRkZGRkAFZQOCAoAAAAkAEAnQEqAwACAAFAJiUATpdAAIzQAP74X3/UREFJLD9CjZRL5gAAAA==");
        byte[] progressiveJpeg = progressiveJpeg();
        var assets = new Game3DHudImageAssets(project, (source, format, expected) -> {
            if (format == Game3DHudImageAssets.Format.WEBP) {
                byte[] bytes = new byte[source.remaining()];
                source.get(bytes);
                Path temporary = Files.createTempFile("verified-hud-image", ".webp");
                try {
                    Files.write(temporary, bytes);
                    var process = new ProcessBuilder(args[0], "-v", "error", "-xerror", "-nostdin", "-threads", "1",
                            "-i", temporary.toString(), "-frames:v", "1", "-threads", "1", "-pix_fmt", "rgba", "-f", "rawvideo", "-")
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    byte[] pixels = process.getInputStream().readNBytes(expected.width() * expected.height() * 4 + 1);
                    if (process.waitFor() != 0 || pixels.length != expected.width() * expected.height() * 4) {
                        throw new IOException("Bad WebP pixel payload");
                    }
                    return expected;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                } finally {
                    Files.deleteIfExists(temporary);
                }
            }
            byte[] bytes = new byte[source.remaining()];
            source.get(bytes);
            var image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) throw new IOException("No image pixels");
            return new Game3DHudImageAssets.Dimensions(image.getWidth(), image.getHeight());
        });
        try {
            for (byte[] fixture : new byte[][]{png, jpeg, webp, lossy, alpha, progressiveJpeg}) {
                var image = assets.importImage(new ByteArrayInputStream(fixture));
                check(Game3DHudImageAssets.isAssetId(image.id()) && image.width() == 3 && image.height() == 2
                        && image.size() == fixture.length, "verified bytes and metadata");
                check(Arrays.equals(assets.read(image.id()).bytes(), fixture), "verified readback");
                check(assets.importImage(new ByteArrayInputStream(fixture)).equals(image), "same bytes deduplicate");
                var shortBytes = Arrays.copyOf(fixture, fixture.length / 2);
                rejects(() -> assets.importImage(new ByteArrayInputStream(shortBytes)), "truncated image");
                byte[] tail = Arrays.copyOf(fixture, fixture.length + 4);
                rejects(() -> assets.importImage(new ByteArrayInputStream(tail)), "disguised payload appended to image");
            }
            byte[] invalidCrc = png.clone();
            invalidCrc[29] ^= 1;
            rejects(() -> assets.importImage(new ByteArrayInputStream(invalidCrc)), "PNG CRC mismatch");
            rejects(() -> assets.importImage(new ByteArrayInputStream("not an image".getBytes(java.nio.charset.StandardCharsets.UTF_8))), "not an image");
            rejects(() -> assets.importImage(new ByteArrayInputStream(new byte[Game3DHudImageAssets.MAX_BYTES + 1])),
                    "oversize stream");
            rejects(() -> assets.importImage(new ByteArrayInputStream(encoded("png", 2_049, 1))), "too wide");
            rejects(() -> assets.importImage(new ByteArrayInputStream(encoded("png", 1_800, 1_200))), "too many decoded pixels");
            var failDecoder = new Game3DHudImageAssets(project, (bytes, format, bounds) -> { throw new IOException("bad pixels"); });
            rejects(() -> failDecoder.importImage(new ByteArrayInputStream(png)), "cannot rely on headers alone");
            var wrongDimensions = new Game3DHudImageAssets(project,
                    (bytes, format, bounds) -> new Game3DHudImageAssets.Dimensions(bounds.height(), bounds.width()));
            rejects(() -> wrongDimensions.importImage(new ByteArrayInputStream(png)), "decoded bounds mismatch");
            rejects(() -> assets.read("../outside"), "invalid content ID");
            var id = assets.importImage(new ByteArrayInputStream(png)).id();
            Path vault = project.resolve(Game3DHudImageAssets.DIRECTORY);
            Path path = vault.resolve(id + ".image");
            Files.delete(path);
            rejects(() -> assets.read(id), "deleted asset");
            Files.write(path, jpeg);
            rejects(() -> assets.read(id), "replaced by another valid image");
            rejects(() -> assets.importImage(new ByteArrayInputStream(png)), "reimport cannot silently overwrite corrupt asset");
            check(Arrays.equals(jpeg, Files.readAllBytes(path)), "preserve prior corrupt bytes for recovery");
            Files.delete(path);
            Files.createSymbolicLink(path, vault.resolve(assets.importImage(new ByteArrayInputStream(jpeg)).id() + ".image"));
            rejects(() -> assets.read(id), "symbolic link asset");
            try (var files = Files.list(vault)) {
                check(files.allMatch(file -> file.getFileName().toString().endsWith(".image")), "no unfinished import files");
            }
            System.out.println("PASS: PNG, JPEG and WebP real pixels, digest, dedup, limits, corrupt/missing and unsafe paths.");
        } finally {
            try (var entries = Files.walk(project)) {
                for (Path path : entries.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static byte[] encoded(String format, int w, int h) throws IOException {
        var image = new BufferedImage(w, h, "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0x993366FF);
        var output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, output)) throw new IOException("No " + format + " writer");
        return output.toByteArray();
    }

    private static byte[] progressiveJpeg() throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var output = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(output)) {
            writer.setOutput(stream);
            var settings = writer.getDefaultWriteParam();
            settings.setProgressiveMode(javax.imageio.ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new javax.imageio.IIOImage(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), null, null), settings);
        } finally {
            writer.dispose();
        }
        return output.toByteArray();
    }

    private interface Checked { void run() throws Exception; }
    private static void rejects(Checked work, String label) throws Exception {
        try { work.run(); } catch (IOException expected) { return; }
        throw new AssertionError(label);
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
}
