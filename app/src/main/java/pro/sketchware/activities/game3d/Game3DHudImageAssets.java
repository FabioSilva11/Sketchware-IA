package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** Bounded, content-addressed project image storage. Always use verified read bytes, not a reopened path. */
final class Game3DHudImageAssets {
    static final String DIRECTORY = "game3d-hud-images";
    static final int MAX_BYTES = 4 * 1024 * 1024;
    static final int MAX_DIMENSION = 2048;
    static final int MAX_PIXELS = 2 * 1024 * 1024;
    // Keep the combined HUD + surface budget aligned with scene_playtest.gd.
    static final int MAX_SCENE_IMAGES = 64;
    static final int MAX_SCENE_PIXELS = 8 * 1024 * 1024;
    private static final String SUFFIX = ".image";
    private static final Pattern ID = Pattern.compile("[0-9a-f]{64}");
    private static final String INVALID = "Imagem inválida ou incompleta. Use PNG, JPEG ou WebP estático.";
    private static final String LIMIT = "A imagem excede 4 MiB, 2048 px por lado ou 2 megapixels.";
    private static final Object PUBLISH_LOCK = new Object();

    enum Format {
        PNG("png", "image/png"), JPEG("jpg", "image/jpeg"), WEBP("webp", "image/webp");
        final String extension;
        final String mime;
        Format(String extension, String mime) { this.extension = extension; this.mime = mime; }
    }

    record Dimensions(int width, int height) {}
    record Asset(String id, Format format, int width, int height, int size) {}
    record Verified(Asset asset, byte[] bytes) {}

    interface Decoder {
        /** Decode all pixels; null, partial results and exceptions are failures. */
        Dimensions decode(ByteBuffer bytes, Format format, Dimensions expected) throws IOException;
    }

    private final Path project;
    private final Decoder decoder;

    Game3DHudImageAssets(Path projectDirectory, Decoder decoder) {
        project = Objects.requireNonNull(projectDirectory).toAbsolutePath().normalize();
        this.decoder = Objects.requireNonNull(decoder);
    }

    static boolean isAssetId(String value) {
        return value != null && ID.matcher(value).matches();
    }

    static boolean isSurfaceTextureFormat(String format) {
        return "png".equals(format) || "jpg".equals(format);
    }

    /** Call on the I/O worker with the detached, validated snapshot from the editor. */
    boolean surfaceTextureFits(JsonObject scene, int targetId, Asset newAsset) throws IOException {
        require(targetId > 0 && newAsset != null && newAsset.format() != null
                        && isAssetId(newAsset.id()) && isSurfaceTextureFormat(newAsset.format().extension),
                "A textura precisa ser uma imagem PNG ou JPEG.");
        var references = sceneImageReferences(scene, targetId, newAsset);
        return fitsSceneImageBudget(references, id -> newAsset.id().equals(id) ? newAsset : read(id).asset());
    }

    static TreeMap<String, String> sceneImageReferences(JsonObject scene, int targetId, Asset replacement)
            throws IOException {
        var references = new TreeMap<String, String>();
        boolean found = targetId == 0;
        for (var value : scene.getAsJsonArray("objects")) {
            var node = value.getAsJsonObject();
            String shape = node.get("shape").getAsString();
            if (targetId > 0 && node.get("id").getAsInt() == targetId) {
                found = Game3DNativeDocument.supportsSurfaceTexture(shape);
                if (found) addImageReference(references, replacement.id(), replacement.format().extension);
                continue;
            }
            var image = node.getAsJsonObject("hud_image".equals(shape) ? "hud_image" : "surface_texture");
            if (image != null) addImageReference(references, image.get("asset_id").getAsString(), image.get("format").getAsString());
        }
        require(found, "O objeto não aceita texturas.");
        return references;
    }

    static void addImageReference(Map<String, String> references, String id, String format) throws IOException {
        String previous = references.putIfAbsent(id, format);
        require(previous == null || previous.equals(format), "Uma imagem do projeto tem formatos incompatíveis.");
    }

    interface MetadataSource { Asset read(String id) throws IOException; }

    static boolean fitsSceneImageBudget(Map<String, String> references, MetadataSource source) throws IOException {
        if (references.size() > MAX_SCENE_IMAGES) return false;
        long pixels = 0;
        for (var reference : references.entrySet()) {
            var asset = source.read(reference.getKey());
            require(asset != null && reference.getValue().equals(asset.format().extension),
                    "O tipo de uma imagem do projeto mudou.");
            pixels += (long) asset.width() * asset.height();
            if (pixels > MAX_SCENE_PIXELS) return false;
        }
        return true;
    }

    /** The caller owns the stream. Validation happens before any file is created. */
    Asset importImage(InputStream source) throws IOException { return importImage(source, false); }

    Asset importSurfaceTexture(InputStream source) throws IOException { return importImage(source, true); }

    private Asset importImage(InputStream source, boolean surfaceTexture) throws IOException {
        if (source == null) throw new IOException("Não foi possível abrir a imagem.");
        byte[] bytes = readBounded(source);
        Asset asset = inspect(bytes, digest(bytes));
        if (surfaceTexture && !isSurfaceTextureFormat(asset.format().extension)) {
            throw new IOException("A textura precisa ser uma imagem PNG ou JPEG.");
        }
        Path directory = vault(true);
        Path target = directory.resolve(asset.id() + SUFFIX);
        synchronized (PUBLISH_LOCK) {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                // A corrupted previous artifact is not silently repaired or overwritten.
                read(asset.id());
                return asset;
            }
            Path temporary = Files.createTempFile(directory, ".hud-image-", ".tmp");
            try {
                try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                    var remaining = ByteBuffer.wrap(bytes);
                    while (remaining.hasRemaining()) output.write(remaining);
                    output.force(true);
                }
                // No copy/non-atomic fallback. Successful publication is all-or-nothing.
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        return asset;
    }

    Verified read(String assetId) throws IOException {
        if (!isAssetId(assetId)) throw new IOException("Identificador da imagem inválido.");
        Path path = vault(false).resolve(assetId + SUFFIX);
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS), "Imagem do projeto não encontrada.");
        byte[] bytes;
        try (InputStream source = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = readBounded(source);
        }
        require(assetId.equals(digest(bytes)), "A imagem foi alterada ou está corrompida.");
        return new Verified(inspect(bytes, assetId), bytes);
    }

    static byte[] renderBytes(Game3DHudImageAssets store, String id, String format) {
        if (store == null || !isAssetId(id)) return new byte[0];
        try {
            var content = store.read(id);
            if (content.asset().format().extension.equals(format)) return content.bytes();
        } catch (IOException | SecurityException inaccessible) {
            // A missing/corrupt reference fails closed in the runtime.
        }
        return new byte[0];
    }

    private Path vault(boolean create) throws IOException {
        require(Files.isDirectory(project, LinkOption.NOFOLLOW_LINKS), "Pasta do projeto inválida.");
        Path directory = project.resolve(DIRECTORY);
        if (create && !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try { Files.createDirectory(directory); }
            catch (FileAlreadyExistsException concurrent) { /* recheck no-follow below */ }
        }
        require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS), "Pasta de imagens inválida ou ausente.");
        return directory;
    }

    private Asset inspect(byte[] bytes, String id) throws IOException {
        require(bytes.length >= 12, INVALID);
        Format format;
        Dimensions expected;
        if (tag(bytes, 0) == 0x89504E47 && tag(bytes, 4) == 0x0D0A1A0A) {
            format = Format.PNG;
            expected = png(bytes);
        } else if (u8(bytes, 0) == 0xFF && u8(bytes, 1) == 0xD8) {
            format = Format.JPEG;
            expected = jpeg(bytes);
        } else if (tag(bytes, 0) == 0x52494646 && tag(bytes, 8) == 0x57454250) {
            format = Format.WEBP;
            expected = webp(bytes);
        } else {
            throw new IOException(INVALID);
        }
        Dimensions actual;
        try {
            actual = decoder.decode(ByteBuffer.wrap(bytes).asReadOnlyBuffer(), format, expected);
        } catch (RuntimeException unsupported) {
            throw new IOException(INVALID, unsupported);
        }
        require(expected.equals(actual), INVALID);
        return new Asset(id, format, expected.width(), expected.height(), bytes.length);
    }

    private static Dimensions png(byte[] bytes) throws IOException {
        Dimensions image = null;
        boolean hasData = false;
        boolean dataEnded = false;
        for (int p = 8; p <= bytes.length - 12; ) {
            int size = tag(bytes, p);
            int type = tag(bytes, p + 4);
            int start = p + 8;
            require(size >= 0 && size <= bytes.length - start - 4, INVALID);
            int end = start + size;
            CRC32 crc = new CRC32();
            crc.update(bytes, p + 4, size + 4);
            require(crc.getValue() == Integer.toUnsignedLong(tag(bytes, end)), INVALID);
            if (image == null) {
                require(type == 0x49484452 && size == 13, INVALID); // IHDR
                image = bounded(tag(bytes, start), tag(bytes, start + 4));
            } else if (type == 0x49444154) { // IDAT
                require(!dataEnded, INVALID);
                hasData |= size != 0;
            } else if (type == 0x49454E44) { // IEND
                require(size == 0 && hasData && end + 4 == bytes.length, INVALID);
                return image;
            } else {
                require(type != 0x49484452 && type != 0x6163544C && type != 0x6663544C && type != 0x66644154, INVALID);
                dataEnded |= hasData;
            }
            p = end + 4;
        }
        throw new IOException(INVALID);
    }

    private static Dimensions jpeg(byte[] bytes) throws IOException {
        Dimensions image = null;
        boolean hasScan = false;
        int p = 2;
        while (p < bytes.length) {
            require(u8(bytes, p++) == 0xFF, INVALID);
            while (p < bytes.length && u8(bytes, p) == 0xFF) p++;
            require(p < bytes.length, INVALID);
            int marker = u8(bytes, p++);
            if (marker == 0xD9) {
                require(hasScan && image != null && p == bytes.length, INVALID);
                return image;
            }
            require(marker >= 0xC0 && marker != 0xD8 && (marker < 0xD0 || marker > 0xD7)
                    && p <= bytes.length - 2, INVALID);
            int size = u8(bytes, p) * 256 + u8(bytes, p + 1);
            require(size >= 2 && size <= bytes.length - p, INVALID);
            int start = p + 2;
            p += size;
            if (marker == 0xC0 || marker == 0xC1 || marker == 0xC2) {
                require(image == null && size >= 11 && u8(bytes, start) == 8, INVALID);
                int height = u8(bytes, start + 1) * 256 + u8(bytes, start + 2);
                int width = u8(bytes, start + 3) * 256 + u8(bytes, start + 4);
                int components = u8(bytes, start + 5);
                require((components == 1 || components == 3) && size == 8 + components * 3, INVALID);
                image = bounded(width, height);
            } else if (marker == 0xDA) {
                require(image != null && size >= 8, INVALID);
                int dataStart = p;
                while (p < bytes.length) {
                    if (u8(bytes, p++) != 0xFF) continue;
                    int prefix = p - 1;
                    while (p < bytes.length && u8(bytes, p) == 0xFF) p++;
                    require(p < bytes.length, INVALID);
                    int next = u8(bytes, p++);
                    if (next == 0 || (next >= 0xD0 && next <= 0xD7)) continue;
                    p = prefix;
                    break;
                }
                require(p > dataStart, INVALID);
                hasScan = true;
            }
        }
        throw new IOException(INVALID);
    }

    private static Dimensions webp(byte[] bytes) throws IOException {
        require(le32(bytes, 4) == bytes.length - 8, INVALID);
        Dimensions extended = null;
        Dimensions pixels = null;
        int p = 12;
        while (p <= bytes.length - 8) {
            int type = tag(bytes, p);
            int size = le32(bytes, p + 4);
            int start = p + 8;
            require(size >= 0 && size <= bytes.length - start, INVALID);
            int end = start + size;
            if (type == 0x56503858) { // VP8X canvas
                require(p == 12 && size == 10 && (u8(bytes, start) & 0xC3) == 0
                        && le24(bytes, start + 1) == 0, INVALID);
                extended = bounded(1 + le24(bytes, start + 4), 1 + le24(bytes, start + 7));
            } else if (type == 0x5650384C) { // VP8L lossless
                require(pixels == null && size > 5 && u8(bytes, start) == 0x2F, INVALID);
                int packed = le32(bytes, start + 1);
                require((packed >>> 29) == 0, INVALID);
                pixels = bounded(1 + (packed & 0x3FFF), 1 + ((packed >>> 14) & 0x3FFF));
            } else if (type == 0x56503820) { // VP8 lossy key frame
                require(pixels == null && size > 10 && (u8(bytes, start) & 1) == 0
                        && le24(bytes, start + 3) == 0x2A019D, INVALID);
                int width = (u8(bytes, start + 6) + (u8(bytes, start + 7) << 8)) & 0x3FFF;
                int height = (u8(bytes, start + 8) + (u8(bytes, start + 9) << 8)) & 0x3FFF;
                pixels = bounded(width, height);
            } else {
                require(extended != null && (type == 0x414C5048 || type == 0x49434350
                        || type == 0x45584946 || type == 0x584D5020), INVALID); // ALPH, ICCP, EXIF, XMP
            }
            if ((size & 1) != 0) require(end < bytes.length && bytes[end++] == 0, INVALID);
            p = end;
        }
        require(p == bytes.length && pixels != null && (extended == null || extended.equals(pixels)), INVALID);
        return pixels;
    }

    private static int tag(byte[] b, int p) {
        return (u8(b, p) << 24) | (u8(b, p + 1) << 16) | (u8(b, p + 2) << 8) | u8(b, p + 3);
    }
    private static int le24(byte[] b, int p) {
        return u8(b, p) | (u8(b, p + 1) << 8) | (u8(b, p + 2) << 16);
    }
    private static int le32(byte[] b, int p) { return le24(b, p) | (u8(b, p + 3) << 24); }
    private static int u8(byte[] b, int p) { return b[p] & 255; }

    private static Dimensions bounded(int w, int h) throws IOException {
        require(w > 0 && h > 0, INVALID);
        require(w <= MAX_DIMENSION && h <= MAX_DIMENSION && (long) w * h <= MAX_PIXELS, LIMIT);
        return new Dimensions(w, h);
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        var result = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (;;) {
            int n = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - result.size() + 1));
            if (n < 0) break;
            if (n == 0) {
                int b = input.read();
                if (b < 0) break;
                buffer[0] = (byte) b;
                n = 1;
            }
            require(n <= MAX_BYTES - result.size(), LIMIT);
            result.write(buffer, 0, n);
        }
        return result.toByteArray();
    }

    private static String digest(byte[] bytes) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder output = new StringBuilder(64);
            for (byte b : hash) {
                output.append(Character.forDigit((b >> 4) & 15, 16));
                output.append(Character.forDigit(b & 15, 16));
            }
            return output.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) throw new IOException(message);
    }
}
