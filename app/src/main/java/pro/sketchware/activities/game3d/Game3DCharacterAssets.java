package pro.sketchware.activities.game3d;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/** Project-local content-addressed vault. Static scene models never use this directory. */
final class Game3DCharacterAssets {
    static final String DIRECTORY = "game3d-character-models";
    record Asset(String id, int size, int joints, List<String> clips) {
        Asset { clips = List.copyOf(clips); }
    }
    record Verified(Asset asset, byte[] bytes) { }
    private final Path project;

    Game3DCharacterAssets(Path projectDirectory) {
        project = projectDirectory.toAbsolutePath().normalize();
    }

    synchronized Asset importGlb(InputStream input) throws IOException {
        byte[] bytes = bounded(input);
        var profile = Game3DCharacterProfile.validate(bytes);
        String id = digest(bytes);
        Path dir = directory(true);
        Path target = dir.resolve(id + ".glb");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return verify(dir, id).asset();
        Path staging = Files.createTempFile(dir, ".character-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(staging, StandardOpenOption.WRITE)) {
                var remaining = ByteBuffer.wrap(bytes);
                while (remaining.hasRemaining()) output.write(remaining);
                output.force(true);
            }
            // A writer racing for the same digest can only publish identical verified bytes.
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(staging);
        }
        return asset(id, bytes.length, profile);
    }

    Asset load(String id) throws IOException { return verify(directory(false), id).asset(); }

    byte[] read(String id) throws IOException { return readVerified(id).bytes(); }

    Verified readVerified(String id) throws IOException { return verify(directory(false), id); }

    /** Godot receives verified bytes (or none), never a file path. */
    static byte[] renderBytes(Game3DCharacterAssets store, String id) {
        if (store == null || !Game3DModelAssets.isAssetId(id)) return new byte[0];
        try { return store.read(id); }
        catch (IOException | SecurityException inaccessible) { return new byte[0]; }
    }

    private Verified verify(Path dir, String id) throws IOException {
        if (!Game3DModelAssets.isAssetId(id)) throw new IOException("Identificador do personagem inválido.");
        Path path = dir.resolve(id + ".glb");
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("GLB do personagem não encontrado.");
        byte[] bytes;
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = bounded(input);
        }
        if (!digest(bytes).equals(id)) throw new IOException("Hash do personagem não confere.");
        return new Verified(asset(id, bytes.length, Game3DCharacterProfile.validate(bytes)), bytes);
    }

    private Path directory(boolean create) throws IOException {
        if (!Files.isDirectory(project, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Pasta de projeto inválida.");
        Path path = project.resolve(DIRECTORY);
        if (create && Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            try { Files.createDirectory(path); }
            catch (java.nio.file.FileAlreadyExistsException race) { /* check actual path below */ }
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Pasta de personagens inválida.");
        return path;
    }

    private static byte[] bounded(InputStream input) throws IOException {
        if (input == null) throw new IOException("Não foi possível abrir o GLB do personagem.");
        var output = new ByteArrayOutputStream(8192);
        var chunk = new byte[8192];
        int count;
        while ((count = input.read(chunk)) != -1) {
            if (count == 0) {
                int value = input.read();
                if (value == -1) break;
                chunk[0] = (byte) value;
                count = 1;
            }
            if (count > Game3DCharacterProfile.MAX_BYTES - output.size()) {
                throw new IOException("GLB de personagem maior que 2 MiB.");
            }
            output.write(chunk, 0, count);
        }
        if (output.size() < 28) throw new IOException("GLB de personagem incompleto.");
        return output.toByteArray();
    }

    private static Asset asset(String id, int size, Game3DCharacterProfile.Metadata profile) {
        return new Asset(id, size, profile.joints(), profile.clips());
    }

    private static String digest(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            var s = new StringBuilder(64);
            for (byte b : digest) {
                s.append(Character.forDigit((b >>> 4) & 0x0f, 16));
                s.append(Character.forDigit(b & 0x0f, 16));
            }
            return s.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
