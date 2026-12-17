package ai.mindconnect.agent.migration.tool;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The tools 0.9.0 renamed, and how each stored form that names a tool takes the new name: a tool binding, a list
 * of names, a map keyed by name, a text that mentions one. Fixed: these are the names that were stored.
 */
final class ToolRenames {

    /** Each former name and the name the tool has now. */
    static final Map<String, String> TOOLS = Map.of(
            "read_document", "document_read",
            "read_document_section", "document_section_read",
            "grep_document", "document_grep");

    /** A former name as a word of its own: {@code read_document} is not found inside {@code read_document_section}. */
    private static final Pattern MENTION = Pattern.compile("\\b(" + String.join("|", TOOLS.keySet()) + ")\\b");

    private ToolRenames() {
    }

    static Set<String> formerNames() {
        return TOOLS.keySet();
    }

    /** The definition's tool bindings and its instructions, in the stored form or the inline form of a workflow. */
    static boolean agent(JsonNode definition, String instructions) {
        if (!(definition instanceof ObjectNode agent)) {
            return false;
        }
        boolean changed = bindings(agent.get("tools"));
        return mentions(agent, instructions) | changed;
    }

    /**
     * Each binding under the tool's new name. A binding that names its tool in {@code overrides.tool} shows it
     * under a name of its own, which stays; that tool is renamed. The overrides lie in the binding's metadata
     * where an agent is stored, on the binding itself where a workflow writes it inline, which may also name the
     * tool in {@code tool} beside its {@code name}.
     */
    static boolean bindings(JsonNode tools) {
        boolean changed = false;
        if (tools == null || !tools.isArray()) {
            return false;
        }
        for (JsonNode tool : tools) {
            if (!(tool instanceof ObjectNode binding)) continue;
            JsonNode overrides = binding.path("metadata").get("overrides");
            if (overrides == null) overrides = binding.get("overrides");
            if (overrides instanceof ObjectNode object && object.path("tool").isTextual()) {
                changed |= renamed(object, "tool");
            } else if (binding.path("tool").isTextual()) {
                changed |= renamed(binding, "tool");
            } else {
                changed |= renamed(binding, "name");
            }
        }
        return changed;
    }

    /** The textual {@code field} of {@code node} under the new name, where it holds a former one. */
    static boolean renamed(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || !TOOLS.containsKey(value.asText())) {
            return false;
        }
        node.put(field, TOOLS.get(value.asText()));
        return true;
    }

    /** A list of tool names with the new names, each once, in its order. */
    static boolean names(JsonNode list) {
        if (!(list instanceof ArrayNode array) || !hasFormer(array)) {
            return false;
        }
        Set<String> names = new LinkedHashSet<>();
        array.forEach(name -> names.add(TOOLS.getOrDefault(name.asText(), name.asText())));
        array.removeAll();
        names.forEach(array::add);
        return true;
    }

    private static boolean hasFormer(ArrayNode array) {
        for (JsonNode name : array) {
            if (name.isTextual() && TOOLS.containsKey(name.asText())) return true;
        }
        return false;
    }

    /** A map keyed by tool name with the new names, where it stood; a new name there already wins. */
    static boolean keys(JsonNode map) {
        if (!(map instanceof ObjectNode object) || TOOLS.keySet().stream().noneMatch(object::has)) {
            return false;
        }
        ObjectNode out = object.objectNode();
        object.fields().forEachRemaining(field -> {
            String renamed = TOOLS.get(field.getKey());
            if (renamed == null) {
                out.set(field.getKey(), field.getValue());
            } else if (!object.has(renamed)) {
                out.set(renamed, field.getValue());
            }
        });
        object.removeAll();
        object.setAll(out);
        return true;
    }

    /** The text in {@code field} with each mention of a former name replaced by the new one. */
    static boolean mentions(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            return false;
        }
        String text = mentions(value.asText());
        if (text.equals(value.asText())) {
            return false;
        }
        node.put(field, text);
        return true;
    }

    static String mentions(String text) {
        Matcher matcher = MENTION.matcher(text);
        return matcher.replaceAll(found -> TOOLS.get(found.group(1)));
    }
}
