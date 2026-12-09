package pro.sketchware.activities.game3d;

import java.util.function.BooleanSupplier;

/** A single event-loop writer: debounce edits, but do not navigate past a failed flush. */
final class Game3DAutosaveQueue {
    interface Timer {
        void post(Runnable task);
        void cancel(Runnable task);
    }

    private final Timer timer;
    private final BooleanSupplier dirty;
    private final BooleanSupplier save;
    private final Runnable onFailure;
    private final Runnable pending = this::flush;

    Game3DAutosaveQueue(Timer timer, BooleanSupplier dirty, BooleanSupplier save, Runnable onFailure) {
        this.timer = timer;
        this.dirty = dirty;
        this.save = save;
        this.onFailure = onFailure;
    }

    void changed() {
        cancel();
        if (dirty.getAsBoolean()) timer.post(pending);
    }

    boolean flush() {
        cancel();
        if (!dirty.getAsBoolean() || save.getAsBoolean()) return true;
        onFailure.run();
        return false;
    }

    void cancel() {
        timer.cancel(pending);
    }
}
