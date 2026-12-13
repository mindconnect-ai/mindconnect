package ai.mindconnect.agent.admin.ui.tool;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tool test dialog: generates an example JSON payload from a tool's parameter schema to prefill
 * the arguments box.
 */
final class JsonSchemaSample {

    private static final int MAX_DEPTH = 5;

    private JsonSchemaSample() {}

    static String example(Map<String, Object> schema, ObjectMapper json) {
        Object value = sample(schema, 0);
        if (!(value instanceof Map<?, ?> m) || m.isEmpty()) {
            return "{}\n";
        }
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n";
        } catch (Exception e) {
            return "{}\n";
        }
    }

    @SuppressWarnings("unchecked")
    private static Object sample(Object node, int depth) {
        if (depth > MAX_DEPTH || !(node instanceof Map<?, ?> raw)) return null;
        Map<String, Object> schema = (Map<String, Object>) raw;

        Object enumVals = schema.get("enum");
        if (enumVals instanceof List<?> l && !l.isEmpty()) return l.get(0);
        if (enumVals instanceof Object[] a && a.length > 0) return a[0];

        String type = firstTypeOfStringOrArray(schema.get("type"));
        return switch (type == null ? "" : type) {
            case "object" -> objectSample(schema, depth);
            case "array" -> arraySample(schema, depth);
            case "string" -> "";
            case "integer", "number" -> 0;
            case "boolean" -> false;
            default -> schema.containsKey("properties") ? objectSample(schema, depth) : null;
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> objectSample(Map<String, Object> schema, int depth) {
        var out = new LinkedHashMap<String, Object>();
        Object props = schema.get("properties");
        if (props instanceof Map<?, ?> p) {
            for (var entry : p.entrySet()) {
                out.put(String.valueOf(entry.getKey()), sample(entry.getValue(), depth + 1));
            }
        }
        return out;
    }

    private static List<Object> arraySample(Map<String, Object> schema, int depth) {
        var out = new ArrayList<>();
        Object items = schema.get("items");
        if (items instanceof Map<?, ?>) {
            out.add(sample(items, depth + 1));
        }
        return out;
    }

    private static String firstTypeOfStringOrArray(Object type) {
        if (type instanceof String s) return s;
        if (type instanceof List<?> l && !l.isEmpty()) return String.valueOf(l.get(0));
        if (type instanceof Object[] a && a.length > 0) return String.valueOf(a[0]);
        return null;
    }
}
