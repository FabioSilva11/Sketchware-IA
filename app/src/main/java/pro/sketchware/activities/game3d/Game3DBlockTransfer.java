package pro.sketchware.activities.game3d;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Short-lived exchange between the editor process and the native block activity.
 * Durable recovery is handled separately by Game3DBlockDraftStore. */
final class Game3DBlockTransfer {
    static final String EXTRA = "game3d_block_transfer";
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    private Game3DBlockTransfer() {}

    private static AtomicFile file(Context context, String token, boolean result) {
        if (token == null || !UUID.fromString(token).toString().equals(token)) {
            throw new IllegalArgumentException("Invalid workspace token");
        }
        File dir = new File(context.getCacheDir(), "game3d-blocks");
        return new AtomicFile(new File(dir, token + (result ? ".result" : ".input")));
    }

    static void write(Context context, String token, boolean result, String json) {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        if (data.length > MAX_BYTES) throw new IllegalArgumentException("Área de blocos grande demais.");
        AtomicFile target = file(context, token, result);
        FileOutputStream stream = null;
        try {
            stream = target.startWrite();
            stream.write(data);
            target.finishWrite(stream);
        } catch (IOException e) {
            if (stream != null) target.failWrite(stream);
            throw new IllegalStateException("Não foi possível gravar os blocos.", e);
        }
    }

    static String read(Context context, String token, boolean result) {
        AtomicFile source = file(context, token, result);
        try {
            if (source.getBaseFile().length() > MAX_BYTES) throw new IOException("Workspace too large");
            return new String(source.readFully(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Não foi possível ler os blocos.", e);
        }
    }

    static void clear(Context context, String token) {
        if (token == null) return;
        file(context, token, false).delete();
        file(context, token, true).delete();
    }
}
