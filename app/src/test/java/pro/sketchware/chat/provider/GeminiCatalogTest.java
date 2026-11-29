package pro.sketchware.chat.provider;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import java.io.IOException;
import java.util.List;
import static org.junit.Assert.*;

public class GeminiCatalogTest {
    private static final HttpUrl ENDPOINT = HttpUrl.get("https://generativelanguage.googleapis.com/v1beta/models");

    @Test public void downloadsAllPagesAndKeepsOnlyGeminiChatModels() throws Exception {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertEquals("test-key", chain.request().header("x-goog-api-key"));
            String token = chain.request().url().queryParameter("pageToken");
            if (token != null) assertEquals("next", token);
            String json = token == null
                    ? "{\"models\":[{\"name\":\"models/gemini-first\",\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/gemini-embedding\",\"supportedGenerationMethods\":[\"embedContent\"]}],\"nextPageToken\":\"next\"}"
                    : "{\"models\":[{\"name\":\"models/gemini-next\",\"supportedGenerationMethods\":[\"generateContent\"]}]}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        }).build();
        assertEquals(List.of("gemini-first", "gemini-next"), GeminiCatalog.fetch(client, ENDPOINT, "test-key"));
    }

    @Test public void rejectedKeyDoesNotProduceACatalog() {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain ->
                new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(403).message("Denied").body(ResponseBody.create(null, "")).build()).build();
        assertThrows(IOException.class, () -> GeminiCatalog.fetch(client, ENDPOINT, "invalid"));
    }
}
