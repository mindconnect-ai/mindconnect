package ai.mindconnect.agent.capabilities.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/** Tells an agent which agents it can hand a task to, and what each is for. */
final class ListAgentsTool implements Tool {

    static final String NAME = "list_agents";

    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Lists the agents you can call with run_agent, with their names and descriptions.",
            Map.of("type", "object", "properties", Map.of(), "required", List.of()));

    private final AgentResolver agentResolver;

    ListAgentsTool(AgentResolver agentResolver) {
        this.agentResolver = agentResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(agentResolver.all().stream()
                .map(agent -> "- " + agent.name()
                        + (agent.metadata().get(SubAgentToolResolver.ORIGIN) instanceof String origin
                                ? " (" + origin + ")" : "")
                        + ": " + agent.description())
                .collect(Collectors.joining("\n")));
    }
}
