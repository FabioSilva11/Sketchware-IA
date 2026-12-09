package pro.sketchware.activities.game3d;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

public final class Game3DBlockDraftStoreSmoke {
    private static final Game3DBlockDraftStore.Scope START =
            new Game3DBlockDraftStore.Scope("012345678901234567", 12, "start");
    private static final String BASE = Game3DBlockDraftStore.fingerprint("schema v1\nprogram={};floating=[]");
    private static final String OTHER_BASE = Game3DBlockDraftStore.fingerprint("changed canonical scene");
    private static final JsonObject INCOMPLETE = JsonParser.parseString("""
            {"blocks":[{"id":1,"op":"if","values":[""]},{"id":2,"op":"move_xyz","values":["","0","0","0"]}],
             "floating":[{"x":12,"y":43,"root":2}],"note":"unfinished 🚀"}
            """).getAsJsonObject();

    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            var child = new Game3DBlockDraftStore(Path.of(args[0]));
            child.save(START, BASE, null, INCOMPLETE);
            Runtime.getRuntime().halt(0); // abrupt process exit, no lifecycle callback
        }
        Path root = Files.createTempDirectory("draft-checkpoint-process");
        var store = new Game3DBlockDraftStore(root);
        check(store.load(START, BASE).isEmpty(), "initial checkpoint absent");
        var writer = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), Game3DBlockDraftStoreSmoke.class.getName(), root.toString())
                .inheritIO().start();
        check(writer.waitFor() == 0, "child process saved before abrupt halt");
        var first = new Game3DBlockDraftStore(root).load(START, BASE).orElseThrow();
        check(first.workspace().equals(INCOMPLETE), "unfinished workspace survives abrupt process exit");
        first.workspace().addProperty("not_saved", 42);
        check(first.workspace().equals(INCOMPLETE), "checkpoint payload is defensively copied");

        var updated = INCOMPLETE.deepCopy();
        updated.addProperty("next_edit", true);
        expect(Game3DBlockDraftStore.ConflictException.class,
                () -> store.load(START, OTHER_BASE), "canonical revision mismatch on load");
        expect(Game3DBlockDraftStore.ConflictException.class,
                () -> store.save(START, OTHER_BASE, first.generation(), updated), "revision mismatch on write");
        expect(Game3DBlockDraftStore.ConflictException.class,
                () -> store.save(START, BASE, null, updated), "cannot replace when expecting no checkpoint");

        var pending = new ArrayList<Callable<Boolean>>();
        for (int i = 0; i < 2; i++) {
            pending.add(() -> {
                try {
                    new Game3DBlockDraftStore(root).save(START, BASE, first.generation(), updated);
                    return true;
                } catch (Game3DBlockDraftStore.ConflictException conflict) { return false; }
            });
        }
        try (var pool = Executors.newFixedThreadPool(2)) {
            var future = pool.invokeAll(pending);
            check(future.get(0).get() ^ future.get(1).get(), "exactly one CAS wins");
        }
        var second = store.load(START, BASE).orElseThrow();
        check(second.workspace().equals(updated) && !second.generation().equals(first.generation()), "new exact generation");
        expect(Game3DBlockDraftStore.ConflictException.class,
                () -> store.delete(START, BASE, first.generation()), "stale save acknowledgement cannot delete newer draft");
        check(new Game3DBlockDraftStore(root).load(START, BASE).orElseThrow().generation().equals(second.generation()),
                "stale deletion preserved latest checkpoint");
        for (var scope : List.of(new Game3DBlockDraftStore.Scope(START.projectId(), 13, START.event()),
                new Game3DBlockDraftStore.Scope(START.projectId(), START.sceneId(), "update"),
                new Game3DBlockDraftStore.Scope("77", START.sceneId(), START.event()))) {
            check(store.load(scope, BASE).isEmpty(), "workspace does not leak across scene, event or project");
        }
        var huge = new JsonObject();
        huge.addProperty("huge", "🗃️".repeat(180_000));
        expect(IOException.class, () -> store.save(START, BASE, second.generation(), huge), "reject oversized write");
        check(store.load(START, BASE).orElseThrow().generation().equals(second.generation()), "oversized write preserved checkpoint");

        Path file;
        try (var paths = Files.walk(root)) {
            file = paths.filter(p -> p.getFileName().toString().endsWith(".json")).findFirst().orElseThrow();
        }
        Path staleTemporary = file.resolveSibling("unfinished.tmp");
        Files.writeString(staleTemporary, "interrupted before rename");
        check(store.load(START, BASE).orElseThrow().generation().equals(second.generation()),
                "temporary candidate is not loaded as authoritative");
        var recovered = store.save(START, BASE, second.generation(), updated);
        check(!Files.exists(staleTemporary) && !recovered.generation().equals(second.generation()),
                "next save reuses the one interrupted temp slot");

        var correct = Files.readString(file);
        for (String changed : List.of(correct.replace("\"version\":1", "\"version\":2"),
                correct.replace("unfinished", "tampered"),
                "{\"format\":")) {
            check(!changed.equals(correct), "fixture really altered");
            Files.writeString(file, changed);
            expect(Game3DBlockDraftStore.CorruptException.class, () -> store.load(START, BASE), "corrupt/unsupported envelope");
            expect(Game3DBlockDraftStore.CorruptException.class,
                    () -> store.save(START, BASE, recovered.generation(), updated), "do not overwrite corrupt envelope");
            expect(Game3DBlockDraftStore.CorruptException.class,
                    () -> store.delete(START, BASE, recovered.generation()), "do not delete corrupt envelope");
            check(Files.readString(file).equals(changed), "damaged bytes preserved");
        }
        Files.writeString(file, correct);
        check(store.delete(START, BASE, recovered.generation()) && store.load(START, BASE).isEmpty(), "delete exact generation");
        var third = store.save(START, BASE, null, updated);
        check(!third.generation().equals(recovered.generation()), "generation not reused after deletion");
        expect(Game3DBlockDraftStore.ConflictException.class,
                () -> store.delete(START, BASE, recovered.generation()), "ABA stale acknowledgment does not delete recreation");
        System.out.println("PASS: abrupt process recovery, isolation, bounded checkpoint, version/checksum, CAS and exact deletion");
    }

    private static void expect(Class<? extends Exception> failure, Throwing run, String description) throws Exception {
        try { run.run(); }
        catch (Exception error) {
            if (failure.isInstance(error)) return;
            throw new AssertionError(description, error);
        }
        throw new AssertionError(description);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    @FunctionalInterface private interface Throwing { void run() throws Exception; }
}
