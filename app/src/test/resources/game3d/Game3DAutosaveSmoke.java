package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Game3DAutosaveSmoke {
    private static final class Clock implements Game3DAutosaveQueue.Timer {
        Runnable next;
        public void post(Runnable task) { next = task; }
        public void cancel(Runnable task) { if (next == task) next = null; }
        void elapse() {
            Runnable callback = next;
            next = null;
            if (callback != null) callback.run();
        }
    }

    public static void main(String[] args) throws IOException {
        Clock clock = new Clock();
        int[] latest = {0}, saved = {0}, attempts = {0}, failures = {0};
        boolean[] fail = {false};
        Game3DAutosaveQueue queue = new Game3DAutosaveQueue(clock, () -> saved[0] != latest[0], () -> {
            attempts[0]++;
            if (fail[0]) return false;
            saved[0] = latest[0];
            return true;
        }, () -> failures[0]++);

        queue.changed();
        require(clock.next == null, "clean changes don't schedule");
        latest[0] = 1;
        queue.changed();
        latest[0] = 2;
        queue.changed();
        require(attempts[0] == 0, "burst does not write before debounce");
        clock.elapse();
        require(attempts[0] == 1 && saved[0] == 2, "debounce writes latest once");

        latest[0] = 3;
        queue.changed();
        require(queue.flush() && saved[0] == 3 && clock.next == null, "flush writes latest and cancels timer");
        require(queue.flush() && attempts[0] == 2, "clean boundaries do not cause extra write");
        latest[0] = 4;
        fail[0] = true;
        queue.changed();
        clock.elapse();
        require(failures[0] == 1 && saved[0] == 3 && latest[0] == 4 && clock.next == null,
                "failed write keeps saved baseline and editable working state; no retry loop");
        require(!queue.flush() && saved[0] == 3, "failed flush disallows navigation");
        fail[0] = false;
        require(queue.flush() && saved[0] == 4, "explicit retry persists unsaved changes");
        latest[0] = 5;
        queue.changed();
        queue.cancel();
        clock.elapse();
        require(saved[0] == 4, "cancel does not accidentally persist a discarded edit");
        testCollectionWriter(Files.createTempDirectory("game3d-save-test"));
        System.out.println("Game3DAutosaveSmoke PASS");
    }

    private static void testCollectionWriter(Path directory) throws IOException {
        Path destination = directory.resolve("scene-collection-v1.json");
        Path invalidDestination = directory.resolve("invalid.json");
        try {
            var canonical = new Game3DSceneCollection();
            var document = new Game3DNativeDocument();
            require(canonical.fromSingle("Cena 1", document), "create test scene");
            var draft = GameSourceProject3d.fromCollection(canonical.snapshot());
            draft.save(destination);
            var working = GameSourceProject3d.open(destination);
            int second = working.duplicateScene(working.initialId(), "Cena 2");
            require(second > 0 && working.makeInitial(second), "duplicate and change initial");
            require(working.renameScene(second, "Caverna"), "rename duplicate");
            Clock clock = new Clock();
            boolean[] dirty = {true};
            int[] failures = {0};
            Path[] target = {invalidDestination};
            byte[] invalidOriginal = {'{'};
            Files.write(invalidDestination, invalidOriginal);
            Game3DAutosaveQueue queue = new Game3DAutosaveQueue(clock, () -> dirty[0], () -> {
                try {
                    working.copy().save(target[0]);
                    dirty[0] = false;
                    return true;
                } catch (IOException preservation) {
                    return false;
                }
            }, () -> failures[0]++);
            queue.changed();
            clock.elapse();
            require(failures[0] == 1 && dirty[0]
                    && java.util.Arrays.equals(invalidOriginal, Files.readAllBytes(invalidDestination)),
                    "autosave refuses to replace corrupt authoring file");
            require(GameSourceProject3d.open(destination).listScenes().size() == 1,
                    "failed autosave leaves earlier persisted collection in place");
            target[0] = destination;
            require(queue.flush() && !dirty[0], "valid retry flushes latest changes");
            var reopened = GameSourceProject3d.open(destination);
            require(reopened.listScenes().size() == 2 && reopened.initialId() == second
                    && reopened.listScenes().stream().anyMatch(scene -> "Caverna".equals(scene.name())),
                    "actual JSON retains duplicate, name, and initial scene");
        } finally {
            Files.deleteIfExists(invalidDestination);
            Files.deleteIfExists(destination);
            Files.delete(directory);
        }
    }

    private static void require(boolean value, String assertion) {
        if (!value) throw new AssertionError(assertion);
    }
}
