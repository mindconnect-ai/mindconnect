package ai.mindconnect.agent.capabilities.service;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * Hands one task to one of the agents there are. The tool only names agent
 * and task; whoever executes the call lets the agent do it — a loop of its
 * own, a turn in a session of its own — and that answer is the call's result.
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

    /** As a catalog shows it: for no caller, so without names. */
    static final ToolDefinition CATALOGUED = new ToolDefinition(NAME, DESCRIPTION, PARAMETERS);

    private final AgentResolver agentResolver;

    RunAgentTool(AgentResolver agentResolver) {
        this.agentResolver = agentResolver;
    }

    /** With the names in it: a model reads a tool's description far more reliably than it calls list_agents. */
    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, DESCRIPTION + " Available to you: " + String.join(", ", names()) + ".",
                PARAMETERS);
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
     * The task as the model put it, checked against whom it may call before
     * anyone runs it: a wrong name is the model's to correct, so it reads who
     * there is.
     *
     * @throws IllegalArgumentException for a task without an agent or a
     *         message, and for an agent there is none of
     */
    AgentTask agentTask(Map<?, ?> task) {
        if (!(task.get(AGENT) instanceof String name) || name.isBlank()
                || !(task.get(MESSAGE) instanceof String message) || message.isBlank()) {
            throw new IllegalArgumentException("a task needs the agent's \"name\" and a \"message\"");
        }
        AgentDefinition agent = agentResolver.resolve(name).orElseThrow(() -> new IllegalArgumentException(
                "there is no agent named " + name + " you can call. Available to you: " + String.join(", ", names())));
        return new AgentTask(agent.name(), message);
    }

    private List<String> names() {
        return agentResolver.all().stream().map(AgentDefinition::name).toList();
    }
}
