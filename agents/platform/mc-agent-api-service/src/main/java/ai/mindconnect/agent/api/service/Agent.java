package ai.mindconnect.agent.api.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.tool.domain.ToolBindingId;

/**
 * An agent as the REST API shows it: the fields of an {@link AgentEdit} under the same names, so that what is
 * read can be sent back as it is, and what the agent's store says of it. A setting it has none of is
 * {@code null}.
 */
public record Agent(String id, long version, ManagedAgent.Status status, Instant createdAt, Instant updatedAt,
                    String name, String description, String systemPrompt, String welcomeMessage, String group,
                    String icon, String llmConfigName, int maxIterations, Integer maxToolResultChars,
                    Map<String, Object> memory, AgentEdit.Skills skills, List<String> subAgents, boolean callable,
                    List<String> responseReviewers, List<AgentTool> tools) {

    @SuppressWarnings("unchecked")
    public static Agent of(ManagedAgent agent) {
        AgentDefinition definition = agent.definition();
        Map<String, Object> metadata = definition.metadata();
        return new Agent(agent.id().value(), agent.version(), agent.status(), agent.createdAt().orElse(null),
                agent.updatedAt().orElse(null), definition.name(), definition.description(), definition.instructions(),
                agent.welcomeMessage().orElse(null), agent.group().orElse(null), agent.icon().orElse(null),
                definition.modelSettings().model(), definition.maxRounds(),
                metadata.get(ToolResultPlugin.MAX_RESULT_CHARS) instanceof Number page ? page.intValue() : null,
                metadata.get(MemoryPlugin.MEMORY) instanceof Map<?, ?> memory ? (Map<String, Object>) memory : null,
                definition.skills().map(names -> names.isEmpty() ? new AgentEdit.Skills(AgentEdit.Skills.NONE, names)
                        : new AgentEdit.Skills(AgentEdit.Skills.SPECIFIC, names))
                        .orElse(new AgentEdit.Skills(AgentEdit.Skills.ALL, List.of())),
                definition.subAgents(), AgentMetadata.callable(definition), ResponseReviewPlugin.reviewersOf(definition),
                AgentTool.of(definition.tools().stream().map(ToolBindingId::entry).toList()));
    }
}
