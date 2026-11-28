package ai.mindconnect.agent.runtime.capabilities.subagent;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.runtime.api.domain.Session;

/**
 * Hands one task to one of the agents the caller names as its sub-agents.
 * The engine runs the task as a turn in a session of its own, and that
 * turn's answer is the call's result.
 */
final class RunAgentTool implements Tool {

    static final String NAME = "run_agent";
    static final String AGENT = "name";
    static final String MESSAGE = "message";

    private static final String DESCRIPTION = "Delegates a task to a specialist agent and returns its answer. "
            + "Each starts with no memory of this chat, so put everything it needs in the message. NOT for "
            + "reading a file attached to this chat (vector_search) or a file you already have a path for "
            + "(file_read / document tools).";

    private static final Map<String, Object> PARAMETERS = Map.of(
            "type", "object",
            "properties", Map.of(
                    AGENT, Map.of("type", "string",
                            "description", "The name of the agent to call, e.g. \"web-researcher\" or \"file-finder\""),
                    MESSAGE, Map.of("type", "string",
                            "description", "The task or question to send to the agent")),
            "required", List.of(AGENT, MESSAGE));

    private final Roster roster;
    private final Session session;

    RunAgentTool(Roster roster, Session session) {
        this.roster = roster;
        this.session = session;
    }

    /** As a catalog shows it: for no caller, so without names. */
    static final ToolDefinition CATALOGUED = new ToolDefinition(NAME, DESCRIPTION, PARAMETERS);

    /** With the names in it: a model reads a tool's description far more reliably than it calls list_agents. */
    static ToolDefinition definition(List<String> names) {
        return new ToolDefinition(NAME, DESCRIPTION + " Available to you: " + String.join(", ", names) + ".",
                PARAMETERS);
    }

    @Override
    public ToolDefinition definition() {
        return definition(roster.namedByCaller());
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        try {
            return ToolOutput.delegate(agentTask(call.arguments()));
        } catch (IllegalArgumentException e) {
            return ToolOutput.failed("Error: " + e.getMessage());
        }
    }

    /**
     * The task as the model put it, checked against whom the caller may call
     * before the engine opens a session for it: a wrong name is the model's
     * to correct, so it reads who there is.
     *
     * @throws IllegalArgumentException for a task without an agent or a
     *         message, and for an agent the caller may not call
     */
    AgentTask agentTask(Map<?, ?> task) {
        if (!(task.get(AGENT) instanceof String name) || name.isBlank()
                || !(task.get(MESSAGE) instanceof String message) || message.isBlank()) {
            throw new IllegalArgumentException("a task needs the agent's \"name\" and a \"message\"");
        }
        if (roster.find(name, session).isEmpty()) {
            throw new IllegalArgumentException(Roster.unknown(name, roster.names(session)));
        }
        return new AgentTask(name, message);
    }
}
