package pro.sketchware.workspace;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

public class AndroidStudioExportArchiveTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void failedExportPreservesPreviousZip() throws IOException {
        Path output = temp.getRoot().toPath().resolve("app.zip");
        Path generated = temp.newFolder("generated").toPath();
        Files.writeString(generated.resolve("settings.gradle"), "rootProject.name = 'demo'");
        AndroidStudioExportArchive.write(generated, output, Set.of());
        byte[] original = Files.readAllBytes(output);
        Path missingProject = generated.resolve("missing");
        assertThrows(IOException.class, () ->
                AndroidStudioExportArchive.write(missingProject, output, Set.of()));
        assertArrayEquals(original, Files.readAllBytes(output));
        try (Stream<Path> paths = Files.list(output.getParent())) {
            assertEquals(2L, paths.count());
        }
    }

    @Test
    public void failedArchiveWritePreservesOldZipAndRemovesStagingFile() throws IOException {
        Path output = temp.getRoot().toPath().resolve("app.zip");
        Path generated = temp.newFolder("generated").toPath();
        Files.writeString(generated.resolve("settings.gradle"), "rootProject.name = 'demo'");
        AndroidStudioExportArchive.write(generated, output, Set.of());
        byte[] original = Files.readAllBytes(output);
        Path unreadable = generated.resolve("unreadable.txt");
        try {
            Files.createSymbolicLink(unreadable, generated.resolve("missing.txt"));
        } catch (IOException | UnsupportedOperationException unsupported) {
            Assume.assumeNoException(unsupported);
        }
        assertThrows(IOException.class, () ->
                AndroidStudioExportArchive.write(generated, output, Set.of()));
        assertArrayEquals(original, Files.readAllBytes(output));
        try (Stream<Path> paths = Files.list(output.getParent())) {
            assertEquals(2L, paths.count());
        }
    }

    @Test
    public void failedReplacementPreservesExistingDirectoryAndRemovesStagingFile() throws IOException {
        Path root = temp.newFolder("generated").toPath();
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'demo'");
        Path output = temp.newFolder("app.zip").toPath();
        Path marker = output.resolve("keep.txt");
        Files.writeString(marker, "keep original contents");

        assertThrows(IOException.class, () ->
                AndroidStudioExportArchive.write(root, output, Set.of()));

        assertEquals("keep original contents", Files.readString(marker));
        try (Stream<Path> paths = Files.list(output.getParent())) {
            assertEquals(2L, paths.count());
        }
    }

    @Test
    public void successfulExportReplacesZipWithPortableEntriesAndExactExclusions() throws IOException {
        Path output = temp.newFile("app.zip").toPath();
        Files.writeString(output, "old export");
        Path root = temp.newFolder("generated").toPath();
        Path src = Files.createDirectories(root.resolve("app/src/main/java/demo"));
        Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'demo'");
        Files.writeString(src.resolve("DemoDebugActivity.java"), "keep");
        Files.writeString(src.resolve("DebugActivity.java"), "omit");
        Files.writeString(src.resolve("SketchApplication.java"), "omit");

        AndroidStudioExportArchive.write(root, output, Set.of("DebugActivity.java", "SketchApplication.java"));

        try (ZipFile zip = new ZipFile(output.toFile())) {
            assertEquals(2, zip.size());
            assertNotNull(zip.getEntry("app/src/main/java/demo/DemoDebugActivity.java"));
            assertNull(zip.getEntry("app/src/main/java/demo/DebugActivity.java"));
            assertNull(zip.getEntry("app/src/main/java/demo/SketchApplication.java"));
            assertEquals("rootProject.name = 'demo'", new String(
                    zip.getInputStream(zip.getEntry("settings.gradle")).readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void keepsUserProvidedApplicationClassWhenNotExcluded() throws IOException {
        Path root = temp.newFolder("generated").toPath();
        Path output = temp.getRoot().toPath().resolve("app.zip");
        Files.writeString(root.resolve("SketchApplication.java"), "user application");
        AndroidStudioExportArchive.write(root, output, Set.of("DebugActivity.java"));

        try (ZipFile zip = new ZipFile(output.toFile())) {
            assertNotNull(zip.getEntry("SketchApplication.java"));
        }
    }
}
