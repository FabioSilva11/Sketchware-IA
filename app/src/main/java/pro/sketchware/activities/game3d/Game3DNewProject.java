package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/** Creates the empty scene before the project becomes visible in the registry. */
public final class Game3DNewProject {
    private Game3DNewProject() {}

    public static synchronized void initialize(Path directory, String sceneName, Path metadata,
                                               byte[] encryptedMetadata) throws IOException {
        Path collectionFile = directory.resolve("scene-collection-v1.json");
        boolean hadData = Files.exists(directory, LinkOption.NOFOLLOW_LINKS);
        if (hadData && !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A pasta do projeto 3D não está disponível.");
        }
        for (String file : new String[]{"scene-collection-v1.json", "scenegraph-v4.json", "scene3d.json"}) {
            if (Files.exists(directory.resolve(file), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("O projeto já tem uma cena.");
            }
        }
        if (Files.exists(metadata, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Já existe um projeto com este identificador.");
        }
        if (encryptedMetadata == null || encryptedMetadata.length == 0) {
            throw new IOException("Não foi possível preparar o registro do projeto.");
        }
        Game3DSceneCollection collection = new Game3DSceneCollection();
        if (collection.create(sceneName) == 0) throw new IOException("Nome da cena inválido.");
        var snapshot = collection.snapshot();
        byte[] starter = snapshot.toString().getBytes(StandardCharsets.UTF_8);

        boolean saved = false;
        try {
            Files.createDirectories(directory);
            Game3DSceneCollection.writeObjectFile(collectionFile, snapshot, Game3DSceneCollection.FILE_LIMIT);
            saved = true;
            publishMetadata(metadata, encryptedMetadata);
        } catch (IOException | RuntimeException failure) {
            try {
                if (saved && Files.isRegularFile(collectionFile, LinkOption.NOFOLLOW_LINKS)
                        && Files.size(collectionFile) == starter.length
                        && Arrays.equals(starter, Files.readAllBytes(collectionFile))) {
                    Files.deleteIfExists(collectionFile);
                }
                if (!hadData) deleteIfEmpty(directory);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static void publishMetadata(Path metadata, byte[] bytes) throws IOException {
        Path parent = metadata.toAbsolutePath().getParent();
        boolean hadParent = Files.exists(parent, LinkOption.NOFOLLOW_LINKS);
        if (hadParent && !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A pasta de registro do projeto não está disponível.");
        }

        Path temporary = null;
        try {
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, "new-project-", ".tmp");
            try (FileChannel file = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer contents = ByteBuffer.wrap(bytes);
                while (contents.hasRemaining()) file.write(contents);
                file.force(true);
            }
            // Same-directory move: publish the complete file without replacing a project that appeared meanwhile.
            Files.move(temporary, metadata);
        } catch (IOException | RuntimeException failure) {
            try {
                if (temporary != null) Files.deleteIfExists(temporary);
                if (!hadParent) deleteIfEmpty(parent);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private static void deleteIfEmpty(Path directory) throws IOException {
        try {
            Files.deleteIfExists(directory);
        } catch (DirectoryNotEmptyException ignored) {
            // Preserve data another operation may have created in the meantime.
        }
    }
}
