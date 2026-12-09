package pro.sketchware.activities.game3d;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class Game3DModelLibrarySmoke {
    public static void main(String[] args) throws Exception {
        Path project = Files.createTempDirectory(Path.of(args[0]), "game3d-library-");
        byte[] glb = Files.readAllBytes(Path.of(args[1]));
        var vault = new Game3DModelAssets(project);
        check(vault.list().isEmpty(), "new project has empty library");
        var original = vault.importGlb(new ByteArrayInputStream(glb), "../Pirâmide.glb");
        vault.importGlb(new ByteArrayInputStream(glb), "Cópia.glb");
        var reopened = new Game3DModelAssets(project);
        var entries = reopened.list();
        check(entries.size() == 1 && entries.get(0).id().equals(original.id())
                && entries.get(0).displayName().equals("Pirâmide"), "one named model after reopening");
        check(Arrays.equals(reopened.read(entries.get(0).id()), glb), "original provider not needed");
        Path directory = original.path().getParent();
        var name = directory.resolve(original.id() + ".name");
        Files.delete(name);
        check(reopened.list().get(0).displayName().contains(original.id().substring(0, 8)), "legacy name fallback");
        Files.writeString(name, "x".repeat(2048));
        check(reopened.list().get(0).displayName().contains(original.id().substring(0, 8)), "oversized sidecar ignored");
        Files.delete(name);
        Files.createSymbolicLink(name, Path.of(args[1]).toAbsolutePath());
        Files.createSymbolicLink(directory.resolve("a".repeat(64) + ".glb"), original.path());
        Files.writeString(directory.resolve("fake.glb"), "fake");
        check(reopened.list().size() == 1, "redirected and malformed filenames excluded");
        check(reopened.list().get(0).displayName().contains(original.id().substring(0, 8)), "redirected name ignored");
        Files.write(original.path(), new byte[glb.length]);
        try {
            reopened.loadForPlacement(original.id());
            throw new AssertionError("modified GLB must not be armed");
        } catch (IOException expected) {
            check(expected.getMessage().contains("identificador"), "modified payload detected by digest");
        }
        System.out.println("Game3DModelLibrarySmoke PASS");
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }
}
