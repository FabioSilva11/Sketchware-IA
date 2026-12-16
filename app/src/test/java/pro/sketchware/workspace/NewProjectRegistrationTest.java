package pro.sketchware.workspace;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

public class NewProjectRegistrationTest {
    @Rule public TemporaryFolder workspace = new TemporaryFolder();

    @Test public void publishesCompleteEntry() throws IOException {
        byte[] contents = {10, 20, 30};
        Path metadata = workspace.getRoot().toPath().resolve("601/project");

        NewProjectRegistration.publish(metadata, contents);

        assertArrayEquals(contents, Files.readAllBytes(metadata));
    }

    @Test public void refusesToOverwriteSavedProject() throws IOException {
        Path metadata = workspace.newFolder("601").toPath().resolve("project");
        byte[] original = {10, 20, 30};
        Files.write(metadata, original);

        assertThrows(IOException.class, () -> NewProjectRegistration.publish(metadata, new byte[]{99}));

        assertArrayEquals(original, Files.readAllBytes(metadata));
    }

    @Test public void failedWriteDoesNotCreateAVisibleEntry() throws IOException {
        Path root = workspace.getRoot().toPath();
        Path empty = root.resolve("602/project");
        Path blocked = Files.write(root.resolve("603"), new byte[]{12});

        assertThrows(IOException.class, () -> NewProjectRegistration.publish(empty, new byte[0]));
        assertThrows(IOException.class, () -> NewProjectRegistration.publish(blocked.resolve("project"), new byte[]{1}));

        assertFalse(Files.exists(empty.getParent()));
        assertArrayEquals(new byte[]{12}, Files.readAllBytes(blocked));
    }

    @Test public void defaultPackageDoesNotDependOnDeviceLanguage() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("com.my.ide", NewProjectRegistration.defaultPackageName("IDE"));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
