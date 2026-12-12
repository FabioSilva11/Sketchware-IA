package pro.sketchware.activities.game;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import pro.sketchware.activities.game.model.GameProject;
import pro.sketchware.activities.game.model.GameProjectRepository;

/** One owner per editor. Never give the worker a mutable scene or view. */
final class GameProjectWriter {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicLong revision = new AtomicLong();
    private final Object commitLock = new Object();

    void schedule(String id, GameProject project, Runnable failure) {
        long ticket = revision.incrementAndGet();
        final String json;
        try {
            json = GameProjectRepository.toJson(project);
        } catch (RuntimeException error) {
            failure.run();
            return;
        }
        IO.execute(() -> {
            synchronized (commitLock) {
                if (ticket != revision.get()) return;
                if (GameProjectRepository.saveSnapshot(id, json)) return;
            }
            ui.post(() -> {
                if (ticket == revision.get()) failure.run();
            });
        });
    }

    // Invalidate queued snapshots and wait for a write already in progress before
    // handing this document to a different activity or starting a build.
    boolean flush(String id, GameProject project) {
        revision.incrementAndGet();
        synchronized (commitLock) {
            return GameProjectRepository.save(id, project);
        }
    }
}
