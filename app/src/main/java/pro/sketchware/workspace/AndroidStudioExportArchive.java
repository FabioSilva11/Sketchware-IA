package pro.sketchware.workspace;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes the generated project as a portable ZIP without damaging an earlier export on failure. */
public final class AndroidStudioExportArchive {

    private AndroidStudioExportArchive() {
    }

    public static void write(Path source, Path output, Set<String> excludedNames) throws IOException {
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Generated project directory not found: " + source);
        }

        Path target = output.toAbsolutePath();
        Path staging = Files.createTempFile(target.getParent(), "studio-export-", ".tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(staging)))) {
                Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        if (!attrs.isRegularFile()) {
                            throw new IOException("Cannot export a non-regular project file: " + file);
                        }
                        if (!excludedNames.contains(file.getFileName().toString())) {
                            String entry = source.relativize(file).toString()
                                    .replace(file.getFileSystem().getSeparator(), "/");
                            zip.putNextEntry(new ZipEntry(entry));
                            Files.copy(file, zip);
                            zip.closeEntry();
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
            // Fail closed if this filesystem cannot atomically replace the old ZIP.
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(staging);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }
}
