package ai.mindconnect.agent.runtime.capabilities.subagent;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.runtime.api.domain.Session;

/** Tells an agent which agents it can hand a task to, and what each is for. */
final class ListAgentsTool implements Tool {

    static final String NAME = "list_agents";

    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Lists the agents you can call with run_agent, with their names and descriptions.",
            Map.of("type", "object", "properties", Map.of(), "required", List.of()));

    private final Roster roster;
    private final Session session;

    ListAgentsTool(Roster roster, Session session) {
        this.roster = roster;
        this.session = session;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(roster.entries(session).stream()
                .map(entry -> "- " + entry.agent().name() + (entry.ofProject() ? " (this project)" : "")
                        + ": " + entry.agent().description())
                .collect(Collectors.joining("\n")));
    }
}
