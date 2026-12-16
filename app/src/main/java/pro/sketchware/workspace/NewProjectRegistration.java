package pro.sketchware.workspace;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/** Writes a complete registry entry before making a new project visible. */
public final class NewProjectRegistration {
    private NewProjectRegistration() {}

    public static String defaultPackageName(String projectName) {
        return "com.my." + projectName.toLowerCase(Locale.ROOT);
    }

    public static synchronized void publish(Path metadata, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) {
            throw new IOException("No project metadata to save.");
        }
        metadata = metadata.toAbsolutePath();
        if (Files.exists(metadata, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(metadata.getFileName().toString());
        }
        Path parent = metadata.getParent();
        boolean hadParent = Files.exists(parent, LinkOption.NOFOLLOW_LINKS);
        if (hadParent && !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The project registry folder is unavailable.");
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
