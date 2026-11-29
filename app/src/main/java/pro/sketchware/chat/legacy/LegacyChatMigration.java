package pro.sketchware.chat.legacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.util.List;

import pro.sketchware.chat.ChatHistoryManager;
import pro.sketchware.chat.ChatMessage;
import pro.sketchware.chat.ChatThread;
import pro.sketchware.chat.port.VoidPortSettings;

/**
 * One-time upgrade from the chat Sketchware shipped before the Axion engine: provider API keys saved as flat
 * preferences ({@code openai_api_key}, {@code groq_api_key}, ...) become provider configs, and conversations saved in
 * {@code void.chatThreadStorageII.json} are imported into the SQLite history.
 */
public final class LegacyChatMigration {
    private static final String TAG = "LegacyChatMigration";
    private static final String PREF_PROVIDERS_DONE = "legacy_providers_migrated_v1";
    private static final String PREF_HISTORY_DONE = "legacy_history_migrated_v1";

    private LegacyChatMigration() {
    }

    public static void run(Context context) {
        SharedPreferences prefs = VoidPortSettings.prefs(context);
        if (!prefs.getBoolean(PREF_HISTORY_DONE, false)) {
            try {
                migrateHistory(context);
                prefs.edit().putBoolean(PREF_HISTORY_DONE, true).apply();
            } catch (Exception e) {
                // Left unmarked: the next start tries again, the old file is untouched.
                Log.w(TAG, "History migration failed", e);
            }
        }
    }

    private static void migrateHistory(Context context) {
        LegacyChatStorage legacy = new LegacyChatStorage(context);
        if (!legacy.exists()) {
            return;
        }
        ChatHistoryManager history = new ChatHistoryManager(context);
        int imported = 0;
        for (String scId : legacy.projectIds()) {
            for (ChatThread thread : legacy.getThreads(scId)) {
                List<ChatMessage> messages = legacy.loadHistory(scId, thread.id);
                if (messages == null || messages.isEmpty()) {
                    continue;
                }
                String threadId = history.createThread(scId);
                history.saveHistory(scId, threadId, messages);
                history.updateThreadSummary(scId, threadId, thread.title, thread.summary, thread.activeModel);
                if (thread.pinned) {
                    history.setThreadPinned(scId, threadId, true);
                }
                imported++;
            }
        }
        legacy.shutdown();
        File file = legacy.getFile();
        if (!file.renameTo(new File(file.getParentFile(), file.getName() + ".imported"))) {
            Log.w(TAG, "Couldn't rename " + file);
        }
        Log.i(TAG, "Imported " + imported + " conversations");
    }
}
