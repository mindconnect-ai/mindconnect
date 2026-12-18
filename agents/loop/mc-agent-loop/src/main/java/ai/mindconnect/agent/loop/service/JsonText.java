package ai.mindconnect.agent.loop.service;

import java.util.Collection;
import java.util.Map;

/**
 * Parsed JSON — maps, lists, strings, numbers, booleans and {@code null}, as a model adapter hands over a
 * tool call's arguments — written back as JSON text. The loop holds no JSON library: this is all it writes.
 */
final class JsonText {

    private JsonText() {
    }

    static String of(Object value) {
        StringBuilder json = new StringBuilder();
        write(value, json);
        return json.toString();
    }

    private static void write(Object value, StringBuilder json) {
        switch (value) {
            case null -> json.append("null");
            case Boolean bool -> json.append(bool);
            case Number number -> json.append(number);
            case Map<?, ?> map -> {
                json.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!first) json.append(',');
                    first = false;
                    string(String.valueOf(entry.getKey()), json);
                    json.append(':');
                    write(entry.getValue(), json);
                }
                json.append('}');
            }
            case Collection<?> items -> {
                json.append('[');
                boolean first = true;
                for (Object item : items) {
                    if (!first) json.append(',');
                    first = false;
                    write(item, json);
                }
                json.append(']');
            }
            default -> string(value.toString(), json);
        }
    }

    private static void string(String text, StringBuilder json) {
        json.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (c < 0x20) {
                        json.append(String.format("\\u%04x", (int) c));
                    } else {
                        json.append(c);
                    }
                }
            }
        }
        json.append('"');
    }
}
