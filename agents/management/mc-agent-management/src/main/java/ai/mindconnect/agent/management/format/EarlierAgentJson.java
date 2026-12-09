package ai.mindconnect.agent.management.format;

import java.time.Instant;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;

/**
 * Reads an agent file of the form the earlier runtime wrote: its fields
 * flat, the prompt as {@code systemPrompt}, the model as
 * {@code llmConfigName}, a memory setting by {@code kind}. What the runtime
 * has a field for goes there; everything else goes into the definition's
 * metadata under the key of the capability that reads it.
 *
 * <p>Read from the JSON itself, not through the earlier runtime's classes:
 * this outlives them.
 */
final class EarlierAgentJson {

    private static final int DEFAULT_MAX_ROUNDS = 10;
    private static final int DEFAULT_WINDOW_SIZE = 20;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private EarlierAgentJson() {
    }

    static ManagedAgent read(JsonNode agent, ObjectMapper json) {
        String name = text(agent, "name");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("An agent file names its agent");
        }
        String id = text(agent, "id") == null ? UUID.randomUUID().toString() : text(agent, "id");
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(AgentDefinition.AGENT_ID, id);
        if (!agent.path("callableByAgents").asBoolean(true)) {
            metadata.put(AgentMetadata.CALLABLE, false);
        }
        List<String> reviewers = names(agent.get("responseReviewers"));
        if (!reviewers.isEmpty()) {
            metadata.put(ResponseReviewPlugin.REVIEWERS, reviewers);
        }
        if (agent.hasNonNull("memoryConfig")) {
            metadata.put(MemoryPlugin.MEMORY, memory(agent.get("memoryConfig")));
        }

        List<ToolBinding> tools = new ArrayList<>();
        for (JsonNode tool : agent.path("tools")) {
            // A tool the agent had switched off is one it does not have.
            if (tool.path("enabled").asBoolean(true)) {
                tools.add(binding(tool, json));
            }
        }
        int rounds = agent.path("maxIterations").asInt(0);
        String model = text(agent, "llmConfigName");
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("The agent file of " + name + " names no model (llmConfigName)");
        }
        AgentDefinition.Builder builder = AgentDefinition.builder()
                .name(name)
                .description(text(agent, "description") == null ? "" : text(agent, "description"))
                .instructions(text(agent, "systemPrompt") == null ? "" : text(agent, "systemPrompt"))
                // The name of an LLM configuration is the model's name to the gateway.
                .model(model)
                .toolBindings(tools)
                .maxRounds(rounds > 0 ? rounds : DEFAULT_MAX_ROUNDS)
                .metadata(metadata)
                .subAgents(names(agent.get("callableAgents")));
        AgentDefinition definition = withSkills(agent.get("skills"), builder).build();
        return new ManagedAgent(AgentId.of(id), definition,
                Optional.ofNullable(text(agent, "group")), Optional.ofNullable(text(agent, "icon")),
                Optional.ofNullable(text(agent, "welcomeMessage")),
                text(agent, "status") == null ? ManagedAgent.Status.ACTIVE
                        : ManagedAgent.Status.valueOf(text(agent, "status").toUpperCase(Locale.ROOT)),
                Optional.ofNullable(instant(agent, "createdAt")), Optional.ofNullable(instant(agent, "updatedAt")),
                agent.path("version").asLong(0));
    }

    private static ToolBinding binding(JsonNode tool, ObjectMapper json) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(ToolBindingId.METADATA_KEY,
                text(tool, "id") == null ? UUID.randomUUID().toString() : text(tool, "id"));
        metadata.put(ToolBinding.OVERRIDES, overrides(tool, json));
        if (text(tool, "description") != null) {
            metadata.put(ToolBinding.DESCRIPTION, text(tool, "description"));
        }
        if (tool.hasNonNull("maxResultChars")) {
            metadata.put(ToolBinding.MAX_RESULT_CHARS, tool.get("maxResultChars").asInt());
        }
        if (tool.path("needsApproval").asBoolean(false)) {
            metadata.put(ToolBinding.NEEDS_APPROVAL, true);
        }
        return new ToolBinding(text(tool, "name"), tool.path("deferred").asBoolean(false), metadata);
    }

    /** The overrides of a flat tool entry, its fixed and required parameters under their current keys. */
    private static Map<String, Object> overrides(JsonNode tool, ObjectMapper json) {
        if (!tool.hasNonNull("overrides")) {
            return Map.of();
        }
        Map<String, Object> overrides = new LinkedHashMap<>(json.convertValue(tool.get("overrides"), MAP));
        renamed(overrides, "params", ToolBinding.FIXED_PARAMETERS);
        renamed(overrides, "requiredParams", ToolBinding.REQUIRED_PARAMETERS);
        return overrides;
    }

    private static void renamed(Map<String, Object> overrides, String earlier, String current) {
        Object value = overrides.remove(earlier);
        if (value != null) {
            overrides.putIfAbsent(current, value);
        }
    }

    /**
     * Every skill is no entry at all, none is an empty list, and the ones
     * named are the list. The switch that came before the mode is still
     * read: on with names is the ones named, on without is every skill, off
     * is none.
     */
    private static AgentDefinition.Builder withSkills(JsonNode skills, AgentDefinition.Builder agent) {
        if (skills == null || skills.isNull()) {
            return agent;
        }
        List<String> names = names(skills.get("names"));
        String mode = skills.hasNonNull("mode") ? skills.get("mode").asText()
                : !skills.hasNonNull("enabled") ? "ALL"
                : !skills.get("enabled").asBoolean() ? "NONE"
                : names.isEmpty() ? "ALL" : "SPECIFIC";
        return switch (mode) {
            case "NONE" -> agent.skills(List.of());
            case "SPECIFIC" -> agent.skills(names);
            default -> agent;
        };
    }

    /** The five strategies of the earlier runtime as the four of this one. */
    private static Map<String, Object> memory(JsonNode config) {
        Map<String, Object> memory = new HashMap<>();
        switch (config.path("kind").asText("")) {
            case "full" -> memory.put("strategy", "full");
            case "none" -> memory.put("strategy", "none");
            case "windowed" -> {
                memory.put("strategy", "window");
                memory.put("maxMessages", config.path("windowSize").asInt(DEFAULT_WINDOW_SIZE));
            }
            case "summarizing_window" -> {
                memory.put("strategy", config.path("autoSummarize").asBoolean(false) ? "compact" : "window");
                fitted(config, "maxConversationRatio", memory);
            }
            case "auto_compact" -> {
                memory.put("strategy", "compact");
                fitted(config, "compactAtRatio", memory);
            }
            default -> throw new IllegalArgumentException(
                    "There is no memory setting of kind '" + config.path("kind").asText("") + "'");
        }
        // Its thresholds were per result; what it asked for is that results go once their turn is over.
        if (config.hasNonNull("toolResultEviction")) {
            memory.put("toolResultPruning", "after_turn");
        }
        return memory;
    }

    private static void fitted(JsonNode config, String ratio, Map<String, Object> memory) {
        if (config.hasNonNull(ratio)) {
            memory.put("maxConversationRatio", config.get(ratio).asDouble());
        }
        if (config.hasNonNull("summaryPlacement")) {
            memory.put("summaryPlacement", config.get("summaryPlacement").asText().toLowerCase(Locale.ROOT));
        }
    }

    private static List<String> names(JsonNode list) {
        List<String> names = new ArrayList<>();
        if (list != null && list.isArray()) {
            list.forEach(name -> names.add(name.asText()));
        }
        return List.copyOf(names);
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    /** Written as text in the earlier runtime's database, and as seconds since the epoch in its files. */
    private static Instant instant(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value != null && value.isNumber()) {
            java.math.BigDecimal seconds = value.decimalValue();
            return Instant.ofEpochSecond(seconds.longValue(),
                    seconds.remainder(java.math.BigDecimal.ONE).movePointRight(9).longValue());
        }
        return text(node, field) == null ? null : Instant.parse(text(node, field));
    }
}
