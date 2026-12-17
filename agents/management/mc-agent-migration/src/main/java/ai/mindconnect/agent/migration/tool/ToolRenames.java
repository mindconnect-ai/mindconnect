package ai.mindconnect.agent.migration.tool;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The tools and parameters 0.9.0 renamed, and how each stored form that names one takes the new name: a tool
 * binding with its fixed and required parameters, a list of names, a map keyed by name, a text that mentions a
 * tool. Fixed: these are the names that were stored.
 */
final class ToolRenames {

    /** Each former name and the name the tool has now. */
    static final Map<String, String> TOOLS = Map.of(
            "read_document", "document_read",
            "read_document_section", "document_section_read",
            "grep_document", "document_grep");

    /** Of each tool by its current name, each former parameter name and the name the parameter has now. */
    static final Map<String, Map<String, String>> PARAMETERS = Map.of(
            "web_read", Map.of("createLinkList", "create_link_list"),
            "web_read_browser", Map.of("createLinkList", "create_link_list"),
            "document_grep", Map.of("context_lines", "context", "case_sensitive", "ignore_case"),
            "web_search", Map.of("max_results", "limit"),
            "vector_search", Map.of("top_k", "limit"));

    /** A former parameter that says the opposite of the one that replaced it: its value is turned round. */
    private static final Set<String> INVERTED = Set.of("case_sensitive");

    /** Reads and writes arguments kept as JSON text. */
    private static final ObjectMapper TEXT = new ObjectMapper();

    /** A former name as a word of its own: {@code read_document} is not found inside {@code read_document_section}. */
    private static final Pattern MENTION = Pattern.compile("\\b(" + String.join("|", TOOLS.keySet()) + ")\\b");

    private ToolRenames() {
    }

    /** The former tool and parameter names: a document that names none of them has nothing to rename. */
    static Set<String> formerNames() {
        Set<String> names = new LinkedHashSet<>(TOOLS.keySet());
        PARAMETERS.values().forEach(renames -> names.addAll(renames.keySet()));
        return names;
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
            JsonNode found = binding.path("metadata").get("overrides");
            ObjectNode overrides = found instanceof ObjectNode object ? object
                    : binding.get("overrides") instanceof ObjectNode object ? object : null;
            String field = overrides != null && overrides.path("tool").isTextual() ? "tool" : null;
            ObjectNode named = field != null ? overrides : binding;
            if (field == null) field = binding.path("tool").isTextual() ? "tool" : "name";
            changed |= renamed(named, field);
            if (overrides != null) {
                String name = named.path(field).asText();
                for (String fixed : List.of("fixedParameters", "params")) {
                    changed |= parameterValues(name, overrides.get(fixed));
                }
                for (String required : List.of("requiredParameters", "requiredParams")) {
                    changed |= parameterNames(name, overrides.get(required));
                }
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

    /** Arguments of {@code tool} keyed by the new parameter names, a turned-round value turned round. */
    static boolean parameterValues(String tool, JsonNode arguments) {
        return parameterKeys(tool, arguments, true);
    }

    /**
     * Texts about the parameters of {@code tool} keyed by the new names; the text of a parameter whose meaning
     * turned round goes, it would say the opposite.
     */
    static Map<String, String> parameterDescriptions(String tool, Map<String, String> descriptions) {
        Map<String, String> renames = PARAMETERS.getOrDefault(tool, Map.of());
        Map<String, String> out = new LinkedHashMap<>();
        descriptions.forEach((name, text) -> {
            String renamed = renames.get(name);
            if (renamed == null) {
                out.put(name, text);
            } else if (!descriptions.containsKey(renamed) && !INVERTED.contains(name)) {
                out.put(renamed, text);
            }
        });
        return out;
    }

    /**
     * The arguments of a call of {@code tool} written as JSON text, keyed by the new parameter names; a text that
     * is no JSON object, such as one with a {@code ${variable}} where a value goes, stays as it is.
     */
    static boolean parameterText(String tool, ObjectNode node, String field) {
        if (!node.path(field).isTextual()) {
            return false;
        }
        try {
            JsonNode arguments = TEXT.readTree(node.get(field).asText());
            if (!parameterValues(tool, arguments)) {
                return false;
            }
            node.put(field, TEXT.writeValueAsString(arguments));
            return true;
        } catch (JsonProcessingException notJson) {
            return false;
        }
    }

    private static boolean parameterKeys(String tool, JsonNode map, boolean values) {
        Map<String, String> renames = PARAMETERS.getOrDefault(tool, Map.of());
        if (!(map instanceof ObjectNode object) || renames.keySet().stream().noneMatch(object::has)) {
            return false;
        }
        ObjectNode out = object.objectNode();
        object.fields().forEachRemaining(field -> {
            String renamed = renames.get(field.getKey());
            JsonNode value = field.getValue();
            if (renamed == null) {
                out.set(field.getKey(), value);
            } else if (!object.has(renamed) && !INVERTED.contains(field.getKey())) {
                out.set(renamed, value);
            } else if (!object.has(renamed) && values) {
                out.put(renamed, !(value.isBoolean() ? value.asBoolean() : Boolean.parseBoolean(value.asText())));
            }
        });
        object.removeAll();
        object.setAll(out);
        return true;
    }

    /** A list of parameter names of {@code tool} with the new names, each once. */
    static boolean parameterNames(String tool, JsonNode list) {
        Map<String, String> renames = PARAMETERS.getOrDefault(tool, Map.of());
        if (!(list instanceof ArrayNode array)) {
            return false;
        }
        boolean former = false;
        for (JsonNode name : array) {
            former |= renames.containsKey(name.asText());
        }
        if (!former) {
            return false;
        }
        Set<String> names = new LinkedHashSet<>();
        array.forEach(name -> names.add(renames.getOrDefault(name.asText(), name.asText())));
        array.removeAll();
        names.forEach(array::add);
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
