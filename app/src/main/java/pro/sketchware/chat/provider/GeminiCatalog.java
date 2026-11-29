package pro.sketchware.chat.provider;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

final class GeminiCatalog {
    static List<String> fetch(OkHttpClient client, HttpUrl endpoint, String key) throws Exception {
        Set<String> models = new LinkedHashSet<>();
        Set<String> pages = new HashSet<>();
        String token = "";
        do {
            if (!pages.add(token)) throw new IOException("Paginação inválida.");
            HttpUrl.Builder url = endpoint.newBuilder().addQueryParameter("pageSize", "100");
            if (!token.isEmpty()) url.addQueryParameter("pageToken", token);
            Request request = new Request.Builder().url(url.build()).header("x-goog-api-key", key).build();
            try (Response response = client.newCall(request).execute()) {
                if (!response.isSuccessful()) throw new IOException("Gemini retornou HTTP " + response.code() + ".");
                if (response.body() == null) throw new IOException("Resposta vazia.");
                JSONObject page = new JSONObject(response.body().string());
                JSONArray list = page.getJSONArray("models");
                for (int i = 0; i < list.length(); i++) {
                    JSONObject model = list.getJSONObject(i);
                    String name = model.optString("name");
                    if (!name.startsWith("models/gemini-") || name.contains("-tts") || name.contains("-image")
                            || name.contains("-robotics") || name.contains("-native-audio")) continue;
                    JSONArray methods = model.optJSONArray("supportedGenerationMethods");
                    for (int j = 0; methods != null && j < methods.length(); j++) {
                        if ("generateContent".equals(methods.optString(j))) {
                            models.add(name.substring("models/".length()));
                            break;
                        }
                    }
                }
                token = page.optString("nextPageToken", "");
            }
        } while (!token.isEmpty());
        if (models.isEmpty()) throw new IOException("Nenhum modelo Gemini de chat disponível.");
        return new ArrayList<>(models);
    }
}
