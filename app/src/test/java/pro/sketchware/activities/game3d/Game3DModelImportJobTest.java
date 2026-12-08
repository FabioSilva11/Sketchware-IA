package pro.sketchware.activities.game3d;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;

public class Game3DModelImportJobTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private final ArrayDeque<Runnable> worker = new ArrayDeque<>();
    private final ArrayDeque<Runnable> main = new ArrayDeque<>();

    private static final class Result implements Game3DModelImportJob.Callback {
        Game3DModelAssets.Asset asset;
        IOException error;
        @Override public void imported(Game3DModelAssets.Asset asset) { this.asset = asset; }
        @Override public void failed(IOException error) { this.error = error; }
    }

    @Test public void sourceIsReadOnWorkerAndClosedBeforeMainDelivery() throws Exception {
        Path project = folder.newFolder().toPath();
        var job = new Game3DModelImportJob(new Game3DModelAssets(project), worker::add, main::add);
        var result = new Result();
        var read = new AtomicBoolean();
        var closed = new AtomicBoolean();
        byte[] glb = golden(null);
        job.submit(new Game3DModelImportJob.Source() {
            @Override public String displayName() { read.set(true); return "../Nome.glb"; }
            @Override public InputStream open() {
                return new ByteArrayInputStream(glb) {
                    @Override public void close() { closed.set(true); }
                };
            }
        }, result);
        assertFalse(read.get());
        assertNull(result.asset);
        worker.remove().run();
        assertTrue(read.get());
        assertTrue(closed.get());
        assertNull(result.asset);
        main.remove().run();
        assertNull(result.error);
        assertEquals("Nome", result.asset.displayName());
        assertArrayEquals(glb, Files.readAllBytes(result.asset.path()));
    }

    @Test public void cancelAndOwnerCloseDoNotTouchTheProjectOrCallBack() throws Exception {
        Path project = folder.newFolder().toPath();
        var job = new Game3DModelImportJob(new Game3DModelAssets(project), worker::add, main::add);
        var result = new Result();
        job.submit(null, result);
        assertTrue(worker.isEmpty());
        job.submit(source(golden(null)), result);
        job.close();
        worker.remove().run();
        assertTrue(main.isEmpty());
        assertNull(result.asset);
        assertNull(result.error);
        assertFalse(Files.exists(project.resolve(Game3DModelAssets.DIRECTORY)));
    }

    @Test public void invalidProviderDataReportsErrorWithoutWritingAndAllowsRetry() throws Exception {
        Path project = folder.newFolder().toPath();
        var job = new Game3DModelImportJob(new Game3DModelAssets(project), worker::add, main::add);
        var invalid = new Result();
        job.submit(source(new byte[]{1, 2}), invalid);
        worker.remove().run();
        main.remove().run();
        assertNotNull(invalid.error);
        assertNull(invalid.asset);
        assertFalse(Files.exists(project.resolve(Game3DModelAssets.DIRECTORY)));
        var retry = new Result();
        job.submit(source(golden("png")), retry);
        worker.remove().run();
        main.remove().run();
        assertNotNull(retry.asset);
    }

    @Test public void busyJobDoesNotScheduleAnotherProviderAndCloseDropsPendingDelivery() throws Exception {
        Path project = folder.newFolder().toPath();
        var job = new Game3DModelImportJob(new Game3DModelAssets(project), worker::add, main::add);
        var running = new Result();
        var rejected = new Result();
        job.submit(source(golden("jpeg")), running);
        job.submit(source(golden(null)), rejected);
        assertEquals(1, worker.size());
        main.remove().run();
        assertNotNull(rejected.error);
        worker.remove().run();
        job.close();
        main.remove().run();
        assertNull(running.asset);
        assertNull(running.error);
        assertTrue(Files.isDirectory(project.resolve(Game3DModelAssets.DIRECTORY)));
    }

    private static Game3DModelImportJob.Source source(byte[] bytes) {
        return new Game3DModelImportJob.Source() {
            @Override public String displayName() { return null; }
            @Override public InputStream open() { return new ByteArrayInputStream(bytes); }
        };
    }

    /** Shared native parser compatibility fixture: real triangle + optional texture and UV/material. */
    static byte[] golden(String textureFormat) throws IOException {
        byte[] texture = null;
        if (textureFormat != null) {
            var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) image.setRGB(x, y, (x + y) % 2 == 0 ? 0x8a3dff : 0x2bb970);
            try (ByteArrayOutputStream encoded = new ByteArrayOutputStream()) {
                if (!ImageIO.write(image, textureFormat, encoded)) throw new IOException("Missing fixture image writer");
                texture = encoded.toByteArray();
            }
        }
        ByteBuffer mesh = ByteBuffer.allocate(60).order(ByteOrder.LITTLE_ENDIAN);
        for (float position : new float[]{0, 0, 0, 1, 0, 0, 0, 1, 0}) mesh.putFloat(position);
        for (float uv : new float[]{0, 0, 1, 0, 0, 1}) mesh.putFloat(uv);
        byte[] bin = Arrays.copyOf(mesh.array(), texture == null ? 60 : 60 + texture.length);
        if (texture != null) System.arraycopy(texture, 0, bin, 60, texture.length);
        String imageView = texture == null ? "" : ",{\"buffer\":0,\"byteOffset\":60,\"byteLength\":" + texture.length + "}";
        String extras = texture == null ? "" : """
                ,"images":[{"bufferView":2,"mimeType":"image/%s"}],"textures":[{"source":0}],
                "materials":[{"pbrMetallicRoughness":{"baseColorTexture":{"index":0}}}]
                """.formatted(textureFormat);
        String json = """
                {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],
                "buffers":[{"byteLength":%d}],
                "bufferViews":[{"buffer":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":24}%s],
                "accessors":[
                  {"bufferView":0,"componentType":5126,"count":3,"type":"VEC3","min":[0,0,0],"max":[1,1,0]},
                  {"bufferView":1,"componentType":5126,"count":3,"type":"VEC2"}
                ],
                "meshes":[{"primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1}%s}]}]%s}
                """.formatted(bin.length, imageView, texture == null ? "" : ",\"material\":0", extras);
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        int jsonPadding = (4 - utf8.length % 4) % 4, binPadding = (4 - bin.length % 4) % 4;
        ByteBuffer output = ByteBuffer.allocate(28 + utf8.length + jsonPadding + bin.length + binPadding).order(ByteOrder.LITTLE_ENDIAN);
        output.putInt(0x46546c67).putInt(2).putInt(output.capacity());
        output.putInt(utf8.length + jsonPadding).putInt(0x4e4f534a).put(utf8);
        for (int i = 0; i < jsonPadding; i++) output.put((byte) ' ');
        output.putInt(bin.length + binPadding).putInt(0x004e4942).put(bin);
        return output.array();
    }
}
