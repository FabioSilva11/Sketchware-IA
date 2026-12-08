package pro.sketchware.activities.game3d;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Android OpenDocument adapter. The owner launches the picker and inserts models only on success. */
final class Game3DModelPicker implements AutoCloseable {
    private static final ThreadPoolExecutor FILES = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), runnable -> new Thread(runnable, "sketchware-glb-import"));

    static { FILES.allowCoreThreadTimeOut(true); }

    private final Context application;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Game3DModelImportJob job;
    private boolean closed;

    Game3DModelPicker(Context context, Path projectDirectory) {
        application = context.getApplicationContext();
        job = new Game3DModelImportJob(new Game3DModelAssets(projectDirectory), FILES, command -> main.post(command));
    }

    static ActivityResultContracts.OpenDocument openDocument() {
        return new ActivityResultContracts.OpenDocument();
    }

    static String[] mimeTypes() {
        // Some DocumentsProviders expose unknown .glb files as an octet stream.
        return new String[]{"model/gltf-binary", "application/octet-stream"};
    }

    /** Call from the Android result callback. No persistable URI permission or conversion to a path. */
    void importSelection(@Nullable Uri selection, Game3DModelImportJob.Callback callback) {
        if (selection == null || closed) return;
        // A picker may return a malicious or non-document URI. Reject before querying any provider.
        if (!isOpenDocumentUri(selection)) {
            main.post(() -> {
                if (!closed) callback.failed(new IOException("Escolha um arquivo GLB pelo seletor de documentos."));
            });
            return;
        }
        ContentResolver resolver = application.getContentResolver();
        job.submit(new Game3DModelImportJob.Source() {
            @Override public String displayName() {
                try (Cursor row = resolver.query(selection, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (row != null && row.moveToFirst()) {
                        int index = row.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (index >= 0) return row.getString(index);
                    }
                } catch (RuntimeException unavailableName) {
                    // Display metadata is optional; the verified blob gets a digest-based filename regardless.
                }
                return null;
            }

            @Override public InputStream open() throws IOException {
                try {
                    return resolver.openInputStream(selection);
                } catch (IOException | RuntimeException inaccessible) {
                    throw new IOException("Não foi possível abrir o GLB selecionado.", inaccessible);
                }
            }
        }, callback);
    }

    private boolean isOpenDocumentUri(Uri selection) {
        try {
            String authority = selection.getAuthority();
            return ContentResolver.SCHEME_CONTENT.equals(selection.getScheme())
                    && authority != null && !authority.isEmpty()
                    && DocumentsContract.isDocumentUri(application, selection);
        } catch (RuntimeException malformedOrUnavailable) {
            return false;
        }
    }

    @Override public void close() {
        closed = true;
        job.close();
    }
}
