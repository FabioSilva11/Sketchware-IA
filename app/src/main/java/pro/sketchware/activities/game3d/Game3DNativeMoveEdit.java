package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;

/** Applies one validated renderer proposal as a single document edit. */
final class Game3DNativeMoveEdit {
    private Game3DNativeMoveEdit() { }

    static boolean apply(Game3DNativeDocument document, int id, String coordinates) {
        return applyTransform(document, id, coordinates, "position");
    }

    static boolean applyScale(Game3DNativeDocument document, int id, String coordinates) {
        return applyTransform(document, id, coordinates, "scale");
    }

    private static boolean applyTransform(Game3DNativeDocument document, int id, String coordinates, String field) {
        if (id <= 0 || coordinates == null || coordinates.length() > 160) return false;
        JsonObject node = document.getObject(id);
        // Parent state affects rendered visibility and selection. Follow the validated
        // hierarchy so an invisible, inactive or locked group also blocks its children.
        for (JsonObject ancestor = node; ; ) {
            if (ancestor == null || ancestor.get("locked").getAsBoolean()
                    || !ancestor.get("visible").getAsBoolean() || !ancestor.get("active").getAsBoolean()) {
                return false;
            }
            int parent = ancestor.get("parent_id").getAsInt();
            if (parent == 0) break;
            ancestor = document.getObject(parent);
        }
        try (JsonReader input = new JsonReader(new StringReader(coordinates))) {
            input.setStrictness(Strictness.STRICT);
            JsonElement value = JsonParser.parseReader(input);
            if (!value.isJsonArray() || input.peek() != JsonToken.END_DOCUMENT) return false;
            JsonArray vector = value.getAsJsonArray();
            if (vector.size() != 3) return false;
            JsonArray old = node.getAsJsonArray(field);
            boolean changed = false;
            for (int i = 0; i < vector.size(); i++) {
                JsonElement axis = vector.get(i);
                if (!axis.isJsonPrimitive() || !axis.getAsJsonPrimitive().isNumber()
                        || !Double.isFinite(axis.getAsDouble())) return false;
                changed |= axis.getAsDouble() != old.get(i).getAsDouble();
            }
            if (!changed) return false;
            JsonObject patch = new JsonObject();
            patch.add(field, vector);
            // The document's existing schema validator enforces coordinate range.
            return document.updateObject(id, patch);
        } catch (IOException | RuntimeException malformed) {
            return false;
        }
    }
}
