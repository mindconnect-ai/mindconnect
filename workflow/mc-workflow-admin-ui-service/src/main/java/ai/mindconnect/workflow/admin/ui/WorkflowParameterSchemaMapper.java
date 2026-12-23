package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.workflow.domain.WorkflowData;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Workflow admin UI: a workflow parameter between its form and its schema; untouched fields arrive as null, and a default that does not parse stays text so the engine reports the real error. */
final class WorkflowParameterSchemaMapper {

    private WorkflowParameterSchemaMapper() {
    }

    static Schema requireParam(WorkflowData data, String name) {
        Schema prop = data.getParams() == null ? null : data.getParams().getProperties().get(name);
        if (prop == null) {
            throw new NoSuchStepException("parameter '" + name + "'");
        }
        return prop;
    }

    static Schema schemaFrom(Map<String, Object> form) {
        String type = formText(form, "type", "string");
        String enumValues = formText(form, "enumValues", "");
        Schema prop = switch (type) {
            case "multiline" -> Schema.string().multiline();
            case "path" -> Schema.string().path();
            case "integer" -> Schema.integer();
            case "number" -> Schema.number();
            case "boolean" -> Schema.bool();
            case "enum" -> Schema.enumOf(Arrays.stream(enumValues.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new));
            case "array" -> Schema.array(itemSchemaFor(
                    String.valueOf(form.getOrDefault("itemType", "string"))));
            case "object" -> Schema.object();
            default -> Schema.string();
        };
        String description = formText(form, "description", "").trim();
        if (!description.isEmpty()) {
            prop.description(description);
        }
        String defaultValue = formText(form, "defaultValue", "").trim();
        if (!defaultValue.isEmpty()) {
            prop.defaultValue(switch (prop.getType()) {
                case INTEGER -> parseOr(defaultValue, () -> Long.parseLong(defaultValue));
                case NUMBER -> parseOr(defaultValue, () -> Double.parseDouble(defaultValue));
                case BOOLEAN -> Boolean.parseBoolean(defaultValue);
                default -> defaultValue;
            });
        }
        return prop;
    }

    static String typeValue(Schema prop) {
        if (prop.getType() == Schema.Type.STRING && prop.getFormat() == Schema.Format.MULTILINE) {
            return "multiline";
        }
        if (prop.getType() == Schema.Type.STRING && prop.getFormat() == Schema.Format.PATH) {
            return "path";
        }
        return prop.getType().name().toLowerCase(Locale.ROOT);
    }

    static String typeLabel(Schema prop) {
        if (prop.getType() == Schema.Type.ENUM) {
            return "enum: " + String.join(" | ", prop.getEnumValues());
        }
        return typeValue(prop);
    }

    private static String formText(Map<String, Object> form, String key, String fallback) {
        Object value = form.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private static Object parseOr(String raw, Supplier<Object> parser) {
        try {
            return parser.get();
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    private static Schema itemSchemaFor(String itemType) {
        return switch (itemType) {
            case "integer" -> Schema.integer();
            case "number" -> Schema.number();
            case "boolean" -> Schema.bool();
            case "object" -> Schema.object();
            default -> Schema.string();
        };
    }
}
