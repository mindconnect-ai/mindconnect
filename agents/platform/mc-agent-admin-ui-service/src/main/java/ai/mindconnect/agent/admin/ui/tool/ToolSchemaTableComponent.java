package ai.mindconnect.agent.admin.ui.tool;

import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiTable;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Tool catalog and agent tool screens: a tool's JSON-Schema parameters as a readable table. */
public final class ToolSchemaTableComponent {

    private ToolSchemaTableComponent() {}

    public static UiNode render(String id, Object schemaObject) {
        return render(id, schemaObject, "Parameters");
    }

    public static UiNode render(String id, Object schemaObject, String title) {
        if (!(schemaObject instanceof Map<?, ?> schema)
                || !(schema.get("properties") instanceof Map<?, ?> properties)
                || properties.isEmpty()) {
            return null;
        }
        Set<String> required = new HashSet<>();
        if (schema.get("required") instanceof Collection<?> names) {
            names.forEach(name -> required.add(String.valueOf(name)));
        }

        UiTable table = UiTable.of(id, title).stackOnMobile(true)
                .column(UiTable.Column.text("param", "Parameter"))
                .column(UiTable.Column.text("type", "Type"))
                .column(UiTable.Column.text("required", "Required"))
                .column(UiTable.Column.text("description", "Description"));
        properties.forEach((name, spec) -> table.row(Map.of(
                "id", String.valueOf(name),
                "param", String.valueOf(name),
                "type", typeWithDefault(spec),
                "required", required.contains(String.valueOf(name)) ? "yes" : "",
                "description", descriptionOf(spec))));
        return table;
    }

    private static String typeOf(Object specObject) {
        if (!(specObject instanceof Map<?, ?> spec)) {
            return "";
        }
        String type = str(spec.get("type"));
        if (spec.get("enum") instanceof Collection<?> values && !values.isEmpty()) {
            return type + " (" + values.stream().map(String::valueOf)
                    .collect(Collectors.joining(" | ")) + ")";
        }
        if ("array".equals(type) && spec.get("items") instanceof Map<?, ?> items) {
            String itemType = str(items.get("type"));
            return itemType.isEmpty() ? "array" : "array<" + itemType + ">";
        }
        String format = str(spec.get("format"));
        return format.isEmpty() ? type : type + " (" + format + ")";
    }

    private static String typeWithDefault(Object specObject) {
        String type = typeOf(specObject);
        if (specObject instanceof Map<?, ?> spec && spec.get("default") != null) {
            return type + ", default: " + spec.get("default");
        }
        return type;
    }

    private static String descriptionOf(Object specObject) {
        return specObject instanceof Map<?, ?> spec ? str(spec.get("description")) : "";
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
