package pro.sketchware.activities.game3d;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

public class Game3DModelAssetsTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static final String SIMPLE = """
            {
              "asset":{"version":"2.0"}, "scene":0,
              "scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
              "buffers":[{"byteLength":36}],
              "bufferViews":[{"buffer":0,"byteLength":36}],
              "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3","min":[0,0,0],"max":[1,1,0]}],
              "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}]
            }
            """;

    @Test public void importsAuthenticContentAddressedTriangle() throws Exception {
        Path project = folder.newFolder().toPath();
        var store = new Game3DModelAssets(project);
        byte[] bytes = triangle();
        var imported = store.importGlb(new ByteArrayInputStream(bytes), "../../not\\Fábio\u202E.glb");
        assertEquals("Fábio", imported.displayName());
        assertTrue(Game3DModelAssets.isAssetId(imported.id()));
        assertEquals(bytes.length, imported.size());
        assertEquals(project.resolve("game3d-models").resolve(imported.id() + ".glb"), imported.path());
        assertEquals(imported.path(), store.find(imported.id()));
        assertArrayEquals(bytes, store.read(imported.id()));
        var second = store.importGlb(new ByteArrayInputStream(bytes), "novo nome.glb");
        assertEquals("novo nome", second.displayName());
        assertEquals(imported.id(), second.id());
        try (var actual = Files.list(imported.path().getParent())) {
            assertEquals(java.util.Set.of(imported.id() + ".glb", imported.id() + ".name"),
                    actual.map(path -> path.getFileName().toString()).collect(java.util.stream.Collectors.toSet()));
        }
        var reopened = new Game3DModelAssets(project).list();
        assertEquals(1, reopened.size());
        assertEquals(imported.id(), reopened.get(0).id());
        assertEquals(imported.displayName(), reopened.get(0).displayName());
    }

    @Test public void rejectsMutatedMissingAndPathLikeIds() throws Exception {
        var store = new Game3DModelAssets(folder.newFolder().toPath());
        var asset = store.importGlb(new ByteArrayInputStream(triangle()), null);
        assertEquals("Modelo 3D", asset.displayName());
        assertFalse(Game3DModelAssets.isAssetId(asset.id().toUpperCase(java.util.Locale.ROOT)));
        assertThrows(IOException.class, () -> store.find("../" + asset.id()));
        assertThrows(IOException.class, () -> store.find(asset.id() + ".glb"));
        assertThrows(IOException.class, () -> store.find("0".repeat(64)));
        Files.write(asset.path(), new byte[]{7});
        assertThrows(IOException.class, () -> store.find(asset.id()));
        assertThrows(IOException.class, () -> store.importGlb(new ByteArrayInputStream(triangle()), "x"));
    }

    @Test public void refusesRedirectedFolderAndModelSymlinks() throws Exception {
        Path project = folder.newFolder().toPath();
        Path unrelated = folder.newFolder().toPath();
        Path storePath = project.resolve("game3d-models");
        Files.createSymbolicLink(storePath, unrelated);
        var store = new Game3DModelAssets(project);
        assertThrows(IOException.class, () -> store.importGlb(new ByteArrayInputStream(triangle()), "x"));
        try (var actual = Files.list(unrelated)) { assertEquals(0, actual.count()); }
        Files.delete(storePath);
        var asset = store.importGlb(new ByteArrayInputStream(triangle()), "x");
        Files.delete(asset.path());
        Path outsideModel = Files.write(unrelated.resolve("another.glb"), triangle());
        Files.createSymbolicLink(asset.path(), outsideModel);
        assertThrows(IOException.class, () -> store.read(asset.id()));
    }

    @Test public void boundedCopyRejectsOversizedStreamWithoutCreatingStore() throws Exception {
        Path project = folder.newFolder().toPath();
        var store = new Game3DModelAssets(project);
        InputStream tooMuch = new InputStream() {
            private int left = Game3DModelAssets.MAX_BYTES + 1;
            @Override public int read() { if (left <= 0) return -1; left--; return 0; }
            @Override public int read(byte[] into, int start, int size) {
                if (left <= 0) return -1;
                int count = Math.min(left, size);
                Arrays.fill(into, start, start + count, (byte) 0);
                left -= count;
                return count;
            }
        };
        assertThrows(IOException.class, () -> store.importGlb(tooMuch, "tiny.glb"));
        assertFalse(Files.exists(project.resolve("game3d-models")));
    }

    @Test public void validatesContainerUtf8AndRejectsExternalOrAmbiguousData() throws Exception {
        byte[] valid = triangle();
        Game3DModelAssets.validateGlb(valid);
        byte[] badMagic = valid.clone();
        badMagic[0] = 0;
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(badMagic));
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(Arrays.copyOf(valid, valid.length - 1)));
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(Arrays.copyOf(valid, valid.length + 4)));
        byte[] badEncoding = valid.clone();
        badEncoding[22] = (byte) 0xff;
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(badEncoding));
        String external = SIMPLE.replace("\"byteLength\":36}", "\"byteLength\":36,\"uri\":\"../private.bin\"}");
        assertBadJson(external);
        assertBadJson(SIMPLE.replace("\"version\":\"2.0\"", "\"version\":\"2.0\",\"version\":\"2.0\""));
        assertBadJson(SIMPLE.replace("\"version\":\"2.0\"", "\"version\":\"2.0\",\"extensions\":{\"EXT_bad\":{}}"));
        assertBadJson(SIMPLE.replace("\"scene\":0", "\"scene\":0,\"animations\":[{}]"));
    }

    @Test public void rejectsUntrustedGeometryAndHierarchy() throws Exception {
        assertBadJson(SIMPLE.replace("\"count\":3", "\"count\":80001"));
        assertBadJson(SIMPLE.replace("\"count\":3", "\"count\":2"));
        assertBadJson(SIMPLE.replace("\"count\":3", "\"count\":4"));
        assertBadJson(SIMPLE.replace("\"mesh\":0", "\"mesh\":0,\"children\":[0]"));
        assertBadJson(SIMPLE.replace("\"mesh\":0", "\"mesh\":1"));
        assertBadJson(SIMPLE.replace("\"mesh\":0", "\"mesh\":0,\"translation\":[1e300,0,0]"));
        byte[] notFinite = points();
        ByteBuffer.wrap(notFinite).order(ByteOrder.LITTLE_ENDIAN).putFloat(0, Float.NaN);
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(glb(SIMPLE, notFinite)));
    }

    @Test public void acceptsBoundedEmbeddedPngAndRejectsBadCrcOrDimensions() throws Exception {
        byte[] png = png(1, 1);
        Game3DModelAssets.validateGlb(textured(png));
        byte[] bad = png.clone();
        bad[bad.length - 1] ^= 1;
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(textured(bad)));
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(textured(png(2049, 1))));
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(textured(png(2, 1))));
    }

    @Test public void acceptsAndBoundsEmbeddedBaselineJpeg() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1, 1,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "jpeg", bytes));
        byte[] jpeg = bytes.toByteArray();
        Game3DModelAssets.validateGlb(textured(jpeg, "image/jpeg"));
        jpeg[jpeg.length - 1] = 0;
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(textured(jpeg, "image/jpeg")));
    }

    private static void assertBadJson(String input) throws Exception {
        assertThrows(IOException.class, () -> Game3DModelAssets.validateGlb(glb(input, points())));
    }

    private static byte[] triangle() { return glb(SIMPLE, points()); }

    private static byte[] points() {
        ByteBuffer vertices = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
        for (float coordinate : new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0}) vertices.putFloat(coordinate);
        return vertices.array();
    }

    private static byte[] textured(byte[] png) { return textured(png, "image/png"); }

    private static byte[] textured(byte[] png, String mime) {
        var document = com.google.gson.JsonParser.parseString(SIMPLE).getAsJsonObject();
        document.getAsJsonArray("buffers").get(0).getAsJsonObject().addProperty("byteLength", 36 + png.length);
        var view = new com.google.gson.JsonObject();
        view.addProperty("buffer", 0);
        view.addProperty("byteOffset", 36);
        view.addProperty("byteLength", png.length);
        document.getAsJsonArray("bufferViews").add(view);
        com.google.gson.JsonArray images = new com.google.gson.JsonArray();
        com.google.gson.JsonObject image = new com.google.gson.JsonObject();
        image.addProperty("bufferView", 1);
        image.addProperty("mimeType", mime);
        images.add(image);
        document.add("images", images);
        document.add("textures", com.google.gson.JsonParser.parseString("""
                [{"source":0}]
                """));
        String json = document.toString();
        byte[] data = Arrays.copyOf(points(), 36 + png.length);
        System.arraycopy(png, 0, data, 36, png.length);
        return glb(json, data);
    }

    private static byte[] png(int w, int h) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream png = new DataOutputStream(bytes);
        png.writeLong(0x89504e470d0a1a0aL);
        byte[] header = ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) 6).array();
        chunk(png, "IHDR", header);
        ByteArrayOutputStream pixels = new ByteArrayOutputStream();
        try (DeflaterOutputStream zlib = new DeflaterOutputStream(pixels)) { zlib.write(new byte[]{0, (byte) 255, 0, 0, (byte) 255}); }
        chunk(png, "IDAT", pixels.toByteArray());
        chunk(png, "IEND", new byte[0]);
        return bytes.toByteArray();
    }

    private static void chunk(DataOutputStream png, String tag, byte[] payload) throws IOException {
        byte[] type = tag.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(payload);
        png.writeInt(payload.length);
        png.write(type);
        png.write(payload);
        png.writeInt((int) crc.getValue());
    }

    private static byte[] glb(String document, byte[] binary) {
        byte[] json = document.getBytes(StandardCharsets.UTF_8);
        int jsonPadding = (4 - json.length % 4) % 4, binaryPadding = (4 - binary.length % 4) % 4;
        ByteBuffer glb = ByteBuffer.allocate(28 + json.length + jsonPadding + binary.length + binaryPadding)
                .order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(0x46546c67).putInt(2).putInt(glb.capacity()).putInt(json.length + jsonPadding).putInt(0x4e4f534a).put(json);
        for (int i = 0; i < jsonPadding; i++) glb.put((byte) ' ');
        glb.putInt(binary.length + binaryPadding).putInt(0x004e4942).put(binary);
        return glb.array();
    }
}
