package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * An agent as the flat fields a person compares with its seed and takes one by
 * one, and back: what the definition and the agent say, side by side, and every
 * setting a capability reads under its own name. Without the id, the times and
 * the version: they tell two installations apart, not two versions of an agent.
 */
public final class AgentFieldMapper {

    /** Metadata of a stored definition that says nothing about how the agent works. */
    private static final Set<String> NOT_COMPARED = Set.of(AgentDefinition.AGENT_ID, "earlier.definition");

    /** Where a definition came from: the store sets it on every stored agent, so no seed says or changes it. */
    private static final List<String> ORIGIN_FIELDS = List.of("source", "file");

    /** The fields of the agent around its definition. */
    private static final List<String> AGENT_FIELDS = List.of("group", "icon", "welcomeMessage", "status");

    /** What an agent's definition has a field of its own for; everything else of it is metadata. */
    private static final Set<String> DEFINITION_FIELDS =
            Set.of("name", "description", "instructions", "modelSettings", "tools", "maxRounds");

    private final ObjectMapper objectMapper;

    public AgentFieldMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ObjectNode toFields(ManagedAgent agent) {
        ObjectNode fields = objectMapper.valueToTree(agent.definition());
        ObjectNode metadata = (ObjectNode) fields.remove("metadata");
        fields.remove(ORIGIN_FIELDS);
        fields.put("group", agent.group().orElse(null));
        fields.put("icon", agent.icon().orElse(null));
        fields.put("welcomeMessage", agent.welcomeMessage().orElse(null));
        fields.put("status", agent.status().name());
        metadata.fields().forEachRemaining(entry -> {
            // No reviewers is no reviewers, whether the agent says so with an empty list or not at all.
            boolean noReviewers = ResponseReviewPlugin.REVIEWERS.equals(entry.getKey()) && entry.getValue().isEmpty();
            if (!NOT_COMPARED.contains(entry.getKey()) && !noReviewers) {
                fields.set(entry.getKey(), entry.getValue());
            }
        });
        return fields;
    }

    /** The stored agent with these fields; it stays the agent it is. */
    public ManagedAgent withFields(ManagedAgent stored, ObjectNode fields) {
        ObjectNode definition = fields.deepCopy();
        ObjectNode metadata = objectMapper.createObjectNode();
        metadata.put(AgentDefinition.AGENT_ID, stored.id().value());
        definition.remove(AGENT_FIELDS);
        definition.remove(ORIGIN_FIELDS);
        for (String field : fieldNames(definition)) {
            if (!DEFINITION_FIELDS.contains(field)) {
                metadata.set(field, definition.remove(field));
            }
        }
        definition.set("metadata", metadata);
        try {
            return new ManagedAgent(stored.id(),
                    objectMapper.treeToValue(definition, AgentDefinition.class),
                    Optional.ofNullable(text(fields, "group")), Optional.ofNullable(text(fields, "icon")),
                    Optional.ofNullable(text(fields, "welcomeMessage")),
                    ManagedAgent.Status.valueOf(fields.get("status").asText()),
                    stored.createdAt(), stored.updatedAt(), stored.version());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Not an agent: " + e.getOriginalMessage(), e);
        }
    }

    private static List<String> fieldNames(ObjectNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static String text(ObjectNode fields, String field) {
        return fields.hasNonNull(field) ? fields.get(field).asText() : null;
    }
}
