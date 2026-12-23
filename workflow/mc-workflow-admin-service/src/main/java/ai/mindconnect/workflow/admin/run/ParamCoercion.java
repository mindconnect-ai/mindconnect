package ai.mindconnect.workflow.admin.run;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.schema.Schema;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns the strings a form submits into the types their {@link Schema} declares,
 * once at the boundary between the UI and the engine, so nothing downstream has
 * to re-parse. A value that will not parse stays a string, so the run fails with
 * the engine's own, specific error.
 */
public final class ParamCoercion {

    private final ObjectMapper json;

    public ParamCoercion(JsonMapperFactory json) {
        this.json = json.create();
    }

    /** Coerces every submitted value whose param the schema types. */
    public Map<String, Object> coerce(Schema schema, Map<String, Object> submitted) {
        Map<String, Object> out = new LinkedHashMap<>(submitted);
        if (schema == null || schema.getProperties() == null) {
            return out;
        }
        schema.getProperties().forEach((name, prop) -> {
            if (out.containsKey(name)) {
                out.put(name, coerceValue(prop, out.get(name)));
            }
        });
        return out;
    }

    private Object coerceValue(Schema prop, Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            return value; // already typed, or nothing to coerce
        }
        String s = text.trim();
        try {
            return switch (prop.getType()) {
                case INTEGER -> Long.parseLong(s);
                case NUMBER -> Double.parseDouble(s);
                case BOOLEAN -> Boolean.parseBoolean(s);
                case ARRAY, OBJECT -> json.readValue(s, Object.class); // JSON text -> list/map
                default -> value;
            };
        } catch (Exception malformed) {
            return value; // let the engine report what is actually wrong with it
        }
    }
}
