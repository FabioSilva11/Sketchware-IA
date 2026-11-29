package pro.sketchware.chat.provider;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.util.List;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import pro.sketchware.R;
import pro.sketchware.chat.BaseAppCompatActivity;
import pro.sketchware.chat.port.VoidPortSettings;

public final class IaSettingsActivity extends BaseAppCompatActivity {
    private final OkHttpClient client = new OkHttpClient.Builder().followRedirects(false).build();
    private SharedPreferences prefs;
    private EditText keyField;
    private Button save;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_ia_settings);
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.top_app_bar);
        toolbar.setNavigationOnClickListener(v -> finish());
        prefs = VoidPortSettings.prefs(this);
        keyField = findViewById(R.id.gemini_api_key);
        save = findViewById(R.id.gemini_save);
        status = findViewById(R.id.gemini_status);
        keyField.setText(prefs.getString(VoidPortSettings.providerPrefKey("gemini", "api_key"), ""));
        int count = VoidPortSettings.getProviderModels(prefs, "gemini").size();
        if (count > 0) status.setText(getString(R.string.gemini_saved_models, count));
        save.setOnClickListener(v -> saveKey());
    }

    private void saveKey() {
        String key = keyField.getText().toString().trim();
        if (key.isEmpty()) {
            keyField.setError(getString(R.string.gemini_key_required));
            return;
        }
        save.setEnabled(false);
        keyField.setEnabled(false);
        status.setText(R.string.gemini_loading_models);
        new Thread(() -> {
            try {
                HttpUrl url = HttpUrl.get(VoidPortSettings.defaultBaseForProviderType("gemini") + "/models");
                List<String> models = GeminiCatalog.fetch(client, url, key);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    try {
                        VoidPortSettings.saveGeminiCatalog(prefs, key, models);
                        finishRequest(getString(R.string.gemini_saved_models, models.size()));
                    } catch (org.json.JSONException e) {
                        finishRequest(getString(R.string.gemini_save_failed));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) finishRequest(getString(R.string.gemini_save_failed));
                });
            }
        }, "gemini-models").start();
    }

    private void finishRequest(String message) {
        save.setEnabled(true);
        keyField.setEnabled(true);
        status.setText(message);
    }

    @Override
    protected void onDestroy() {
        client.dispatcher().cancelAll();
        super.onDestroy();
    }
}
