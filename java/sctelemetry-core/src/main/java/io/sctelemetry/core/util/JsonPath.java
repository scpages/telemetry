package io.sctelemetry.core.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;

public final class JsonPath {

    private static final JsonElement NOT_FOUND = new JsonPrimitive("-");

    /** Walk a dotted path (e.g. "telemetry.actor.state") through a JsonElement tree.
     *  Returns "-" (as a JsonPrimitive) for any miss, matching the Node.js behaviour. */
    public static JsonElement getByPath(JsonElement elem, String path) {
        if (elem == null || elem.isJsonNull() || path == null || path.isBlank()) {
            return NOT_FOUND;
        }
        JsonElement current = elem;
        for (String key : path.split("\\.")) {
            if (current == null || current.isJsonNull()) return NOT_FOUND;
            if (current.isJsonObject()) {
                current = current.getAsJsonObject().get(key);
            } else if (current.isJsonArray()) {
                try {
                    int idx = Integer.parseInt(key);
                    JsonArray arr = current.getAsJsonArray();
                    current = (idx >= 0 && idx < arr.size()) ? arr.get(idx) : JsonNull.INSTANCE;
                } catch (NumberFormatException e) {
                    return NOT_FOUND;
                }
            } else {
                return NOT_FOUND;
            }
        }
        return current != null ? current : NOT_FOUND;
    }
}
