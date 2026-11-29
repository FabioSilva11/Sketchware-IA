package pro.sketchware.chat;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.UUID;

/** Opaque tool correlation persisted with history, including provider continuation metadata. */
final class GeminiToolTurn {
    private static final String PREFIX = "gemini-turn:";
    static JSONObject patchParameters() throws org.json.JSONException {
        return new JSONObject().put("type", "OBJECT").put("properties", new JSONObject()
                .put("input", new JSONObject().put("type", "STRING")
                        .put("description", "Complete patch document beginning with *** Begin Patch")))
                .put("required", new JSONArray().put("input"));
    }

    static String capture(JSONObject part) {
        return PREFIX + new JSONArray().put(part.optJSONObject("functionCall").optString("id"))
                .put(part.optString("thoughtSignature")).put(UUID.randomUUID().toString());
    }

    static JSONObject replay(String correlation, JSONObject call, JSONObject response) throws org.json.JSONException {
        JSONObject part = new JSONObject().put("functionCall", call);
        if (correlation.startsWith(PREFIX)) {
            JSONArray meta = new JSONArray(correlation.substring(PREFIX.length()));
            if (!meta.getString(0).isEmpty()) {
                call.put("id", meta.getString(0));
                response.put("id", meta.getString(0));
            }
            if (!meta.getString(1).isEmpty()) part.put("thoughtSignature", meta.getString(1));
        }
        return part;
    }
}
