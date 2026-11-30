package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One top-level field in which a stored record and its seed differ.
 * {@code before} is null when the field is new, {@code after} is null when the
 * seed dropped it. Values are JSON, pretty-printed for objects and arrays; a
 * secret's value is never one of them, see {@link #maskSecret}.
 */
public record FieldChange(String field, String before, String after) {

    /** Fields whose value is a secret: shown only as whether and how it is stored. */
    private static final Set<String> SECRET_FIELDS = Set.of("apiKey");

    /** What differs between two installations, not between two versions: the times, and the version that counts saves. */
    private static final List<String> NOT_COMPARED = List.of("createdAt", "updatedAt", "version");

    /**
     * The fields in which {@code stored} and {@code incoming} differ, as
     * {@code mapper} writes them; empty when they are the same. The seed's field
     * order first, then what only the stored record has. A difference no
     * top-level field shows, or a record that cannot be written, is one pseudo
     * row, so a non-empty result always means "different".
     */
    public static List<FieldChange> between(Object stored, Object incoming, ObjectMapper mapper) {
        try {
            ObjectNode storedNode = mapper.valueToTree(stored);
            ObjectNode incomingNode = mapper.valueToTree(incoming);
            storedNode.remove(NOT_COMPARED);
            incomingNode.remove(NOT_COMPARED);
            if (storedNode.equals(incomingNode)) return List.of();

            Set<String> fields = new LinkedHashSet<>();
            incomingNode.fieldNames().forEachRemaining(fields::add);
            storedNode.fieldNames().forEachRemaining(fields::add);

            List<FieldChange> changes = new ArrayList<>();
            for (String field : fields) {
                JsonNode before = storedNode.get(field);
                JsonNode after = incomingNode.get(field);
                if (before == null ? after == null : before.equals(after)) continue;
                boolean secret = SECRET_FIELDS.contains(field);
                changes.add(new FieldChange(field,
                        secret ? maskSecret(before) : render(before),
                        secret ? maskSecret(after) : render(after)));
            }
            if (changes.isEmpty()) {
                changes.add(new FieldChange("(structural difference)", null, null));
            }
            return changes;
        } catch (Exception e) {
            return List.of(new FieldChange("(could not diff)", null, e.getMessage()));
        }
    }

    /** A secret's value never reaches a diff — only whether and how it is stored. */
    static String maskSecret(JsonNode value) {
        if (value == null) return null;
        String text = value.asText();
        if (EnvVarResolver.containsPlaceholder(text)) return text;
        if (text.startsWith(EncryptionHelper.ENC)) return "(encrypted)";
        return "••••••••";
    }

    /** Containers pretty-printed so a diff stays readable; scalars as-is. */
    private static String render(JsonNode value) {
        if (value == null) return null;
        return value.isContainerNode() ? value.toPrettyString() : value.asText();
    }
}
