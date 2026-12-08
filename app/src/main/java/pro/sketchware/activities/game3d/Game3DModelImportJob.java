package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** I/O half of model import; independent of SAF so stream ownership and cancellation are testable. */
final class Game3DModelImportJob {
    interface Source {
        String displayName();
        InputStream open() throws IOException;
    }

    interface Callback {
        void imported(Game3DModelAssets.Asset asset);
        void failed(IOException error);
    }

    private final Game3DModelAssets store;
    private final Executor worker;
    private final Executor result;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    Game3DModelImportJob(Game3DModelAssets store, Executor worker, Executor result) {
        this.store = store;
        this.worker = worker;
        this.result = result;
    }

    /** A null source is a canceled picker result, not an error or a change to the scene. */
    void submit(Source selection, Callback callback) {
        if (selection == null || closed.get()) return;
        if (!busy.compareAndSet(false, true)) {
            result.execute(() -> {
                if (!closed.get()) callback.failed(new IOException("Aguarde a importação em andamento."));
            });
            return;
        }
        try {
            worker.execute(() -> run(selection, callback));
        } catch (RejectedExecutionException congested) {
            deliver(null, new IOException("O importador está ocupado; tente novamente.", congested), callback);
        }
    }

    /** Drops pending callbacks after owner destruction; an already verified blob may remain deduplicated. */
    void close() { closed.set(true); }

    private void run(Source selection, Callback callback) {
        if (closed.get()) { busy.set(false); return; }
        Game3DModelAssets.Asset asset = null;
        IOException failure = null;
        try {
            String name = selection.displayName();
            if (closed.get()) { busy.set(false); return; }
            try (InputStream stream = selection.open()) {
                if (stream == null) throw new IOException("Não foi possível abrir o GLB selecionado.");
                asset = store.importGlb(stream, name);
            }
        } catch (IOException invalidModel) {
            failure = invalidModel;
        } catch (RuntimeException unreadableProvider) {
            failure = new IOException("Não foi possível ler o GLB selecionado.", unreadableProvider);
        }
        deliver(asset, failure, callback);
    }

    private void deliver(Game3DModelAssets.Asset asset, IOException failure, Callback callback) {
        result.execute(() -> {
            busy.set(false);
            if (closed.get()) return;
            if (failure != null) callback.failed(failure);
            else callback.imported(asset);
        });
    }
}
