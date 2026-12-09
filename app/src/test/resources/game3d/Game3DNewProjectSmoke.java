package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class Game3DNewProjectSmoke {
    public static void main(String[] args) throws Exception {
        Path workspace = Files.createTempDirectory("game3d-creation");
        try {
            Path directory = workspace.resolve(".sketchware/data/918");
            Path metadata = workspace.resolve(".sketchware/mysc/list/918/").resolve("project");
            byte[] registryBytes = "fake encrypted metadata".getBytes(StandardCharsets.UTF_8);
            Game3DNewProject.initialize(directory, "Primeira cena", metadata, registryBytes);
            check(Arrays.equals(registryBytes, Files.readAllBytes(metadata)), "registry metadata persisted");
            Path sceneFile = directory.resolve("scene-collection-v1.json");
            check(Files.isRegularFile(sceneFile), "scene persisted on creation");
            var collection = GameSourceProject3d.open(sceneFile);
            check(collection.initialId() == 1, "first scene selected");
            check(collection.listScenes().getFirst().name().equals("Primeira cena"), "scene name persisted");
            var document = new Game3DNativeDocument();
            check(document.load(collection.readScene(collection.initialId())), "initial scene opened");
            check(document.objects().isEmpty(), "initial scene has no fixture objects");
            check(document.insert("cube", 0, 0, 0) == 1, "IDs start at one");
            check(collection.replaceScene(collection.initialId(), document.snapshot()), "first edit saved");
            collection.save(sceneFile);
            byte[] existing = Files.readAllBytes(sceneFile);
            checkRejected(() -> Game3DNewProject.initialize(directory, "Outro projeto", metadata, registryBytes), "existing collection");
            check(Arrays.equals(existing, Files.readAllBytes(sceneFile)), "existing collection preserved");
            Path legacy = workspace.resolve(".sketchware/data/919");
            Files.createDirectories(legacy);
            Files.writeString(legacy.resolve("scene3d.json"), "prior scene");
            checkRejected(() -> Game3DNewProject.initialize(legacy, "Outro projeto", workspace.resolve(".sketchware/mysc/list/919/project"), registryBytes), "legacy collection");
            check(Files.readString(legacy.resolve("scene3d.json")).equals("prior scene"), "legacy scene preserved");
            check(!Files.exists(legacy.resolve("scene-collection-v1.json")), "legacy scene not shadowed");
            Path failed = workspace.resolve(".sketchware/data/920");
            Path blocked = workspace.resolve(".sketchware/mysc/list/920");
            Files.writeString(blocked, "directory creation will fail");
            checkRejected(() -> Game3DNewProject.initialize(failed, "Sem registro", blocked.resolve("project"), registryBytes), "registry metadata failure");
            check(!Files.exists(failed), "scene and unused data folder rolled back if metadata cannot be written");
            check(Files.readString(blocked).equals("directory creation will fail"), "unrelated obstruction was not touched");
            System.out.println("PASS: empty initial scene, persisted first edit, collision leaves existing projects untouched");
        } finally {
            try (var paths = Files.walk(workspace)) {
                for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    private interface IO { void run() throws IOException; }
    private static void checkRejected(IO operation, String message) throws IOException {
        try { operation.run(); } catch (IOException expected) { return; }
        throw new AssertionError(message);
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
