package pro.sketchware.workspace;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/** Takes a project out of the active workspace before irreversibly unlinking its files. */
final class ProjectDirectoryDeletion {
    @FunctionalInterface
    interface Move {
        void run(Path from, Path to) throws IOException;
    }

    private record StagedPath(Path original, Path staged) {}

    static Path stage(Path stagingParent, List<Path> paths) throws IOException {
        return stage(stagingParent, paths, (from, to) ->
                Files.move(from, to, StandardCopyOption.ATOMIC_MOVE));
    }

    static Path stage(Path stagingParent, List<Path> paths, Move move) throws IOException {
        Path staging = Files.createTempDirectory(stagingParent, ".deleted-project-");
        List<StagedPath> moved = new ArrayList<>();
        try {
            for (Path path : paths) {
                try {
                    // Distinguish absent from inaccessible; Files.exists alone masks both.
                    Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (NoSuchFileException absent) {
                    continue;
                }
                Path destination = staging.resolve(Integer.toString(moved.size()));
                move.run(path, destination);
                moved.add(new StagedPath(path, destination));
            }
            return staging;
        } catch (IOException | RuntimeException failure) {
            for (int i = moved.size() - 1; i >= 0; i--) {
                StagedPath item = moved.get(i);
                try {
                    if (!Files.notExists(item.original(), LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Project path changed during deletion");
                    }
                    move.run(item.staged(), item.original());
                } catch (IOException | RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            // Never recursively delete staging after a failed operation: it can still hold recovery data.
            try {
                Files.delete(staging);
            } catch (IOException | RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    static void purge(Path staging) throws IOException {
        Files.walkFileTree(staging, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private ProjectDirectoryDeletion() {}
}
