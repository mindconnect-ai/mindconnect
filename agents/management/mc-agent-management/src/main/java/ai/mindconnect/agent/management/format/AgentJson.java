package ai.mindconnect.agent.management.format;

import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.jackson.ConventionJsonModule;

/**
 * An agent as a file: the stored form; the earlier flat form is read too, for
 * old exports and seeds.
 */
public final class AgentJson {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };
    private static final int DEFAULT_MAX_ROUNDS = 10;

    private final ObjectMapper json;

    /**
     * @param json reads and writes time stamps as ISO-8601 text, as the stores do; ids and optional values are
     *             read as the stores write them also where it is a plain mapper
     */
    public AgentJson(ObjectMapper json) {
        this.json = json.copy().registerModule(new ConventionJsonModule());
    }

    /**
     * @throws IllegalArgumentException for text that is no agent in either form
     */
    public ManagedAgent read(String content) {
        try {
            JsonNode agent = json.readTree(content);
            if (agent == null || !agent.isObject()) {
                throw new IllegalArgumentException("An agent file holds one JSON object");
            }
            // The definition is what only the stored form has; the earlier one kept its fields flat.
            if (!agent.has("definition")) {
                return EarlierAgentJson.read(agent, json);
            }
            ManagedAgent read = json.treeToValue(withEnumsAsStored((ObjectNode) agent), ManagedAgent.class);
            if (read.definition().metadata().get(MemoryPlugin.MEMORY) instanceof Map<?, ?> memory) {
                MemoryPlugin.check(json.convertValue(memory, MAP));
            }
            return read;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Not an agent: " + e.getOriginalMessage(), e);
        }
    }

    /**
     * The enum values of a file in any case, as the store spells them: a person writes them in lower case. A
     * file without {@code maxRounds} or {@code status} gets what an agent of the earlier form gets.
     */
    private static ObjectNode withEnumsAsStored(ObjectNode agent) {
        ObjectNode copy = agent.deepCopy();
        if (!copy.hasNonNull("status")) {
            copy.put("status", ManagedAgent.Status.ACTIVE.name());
        }
        stored(copy, "status", ManagedAgent.Status.class);
        if (copy.get("definition") instanceof ObjectNode definition) {
            stored(definition, "source", AgentSource.class);
            if (!definition.hasNonNull("maxRounds")) {
                definition.put("maxRounds", DEFAULT_MAX_ROUNDS);
            }
        }
        return copy;
    }

    private static <E extends Enum<E>> void stored(ObjectNode node, String field, Class<E> type) {
        if (node.path(field).isTextual()) {
            node.put(field, AgentFileEnum.parse(type, field, node.get(field).asText()).name());
        }
    }

    public String write(ManagedAgent agent) {
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(agent);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Agent " + agent.definition().name() + " cannot be written", e);
        }
    }
}
