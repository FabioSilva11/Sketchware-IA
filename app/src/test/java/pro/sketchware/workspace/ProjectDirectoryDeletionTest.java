package pro.sketchware.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ProjectDirectoryDeletionTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void failedRegistryMoveRestoresProjectDataAndBackup() throws IOException {
        Path root = tmp.getRoot().toPath();
        Path data = projectDirectory(root, "data/601", "scene");
        Path backup = projectDirectory(root, "bak/601", "recovery");
        Path registry = projectDirectory(root, "list/601", "project");

        assertThrows(IOException.class, () -> ProjectDirectoryDeletion.stage(root,
                List.of(data, backup, registry), (from, to) -> {
                    if (from.equals(registry)) throw new IOException("Test: registry write denied");
                    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
                }));

        assertEquals("scene", Files.readString(data.resolve("scene")));
        assertEquals("recovery", Files.readString(backup.resolve("recovery")));
        assertEquals("project", Files.readString(registry.resolve("project")));
        try (var entries = Files.list(root)) {
            assertEquals(3, entries.count());
        }
    }

    @Test
    public void successRemovesOnlyTheSelectedProject() throws IOException {
        Path root = tmp.getRoot().toPath();
        Path data = projectDirectory(root, "data/601", "scene");
        Path other = projectDirectory(root, "data/602", "other-scene");
        Path backup = projectDirectory(root, "bak/601", "recovery");
        Path registry = projectDirectory(root, "list/601", "project");

        Path staged = ProjectDirectoryDeletion.stage(root, List.of(data, backup, registry));
        assertFalse(Files.exists(data));
        assertFalse(Files.exists(backup));
        assertFalse(Files.exists(registry));
        assertTrue(Files.isRegularFile(other.resolve("other-scene")));
        ProjectDirectoryDeletion.purge(staged);
        assertFalse(Files.exists(staged));
    }

    private static Path projectDirectory(Path root, String relative, String filename) throws IOException {
        Path path = Files.createDirectories(root.resolve(relative));
        Files.writeString(path.resolve(filename), filename);
        return path;
    }
}
