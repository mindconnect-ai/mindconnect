package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/**
 * Hands several independent tasks to agents at once, and the call's result is
 * all their answers together — without depending on the model asking for
 * several tools in one round. Where agents run in sessions, each task may
 * name its sub-agent's session as {@code run_agent} does.
 */
final class RunAgentsTool implements Tool {

    static final String NAME = "run_agents";
    private static final String TASKS = "tasks";

    private static final String DESCRIPTION =
            "Delegates several INDEPENDENT tasks to agents in parallel and returns all their results together. "
                    + "Each task is {\"name\": \"<agent>\", \"message\": \"<self-contained task>\"}. "
                    + "Use this instead of calling run_agent many times when the sub-tasks do not depend on each "
                    + "other — they execute concurrently, so it is much faster. For a single task, or when one "
                    + "task needs another's output, use run_agent.";

    private static final Map<String, Object> AGENT_PARAMETER = Map.of("type", "string",
            "description", "Name of the agent to call, e.g. \"explorer\" or \"web-researcher\"");

    private static final Map<String, Object> MESSAGE_PARAMETER = Map.of("type", "string",
            "description", "The complete, self-contained task for this agent");

    private static final String TASKS_DESCRIPTION =
            "The independent tasks to run in parallel. Each runs as a fresh sub-agent.";

    private static final ToolDefinition DEFINITION = new ToolDefinition(NAME, DESCRIPTION, parameters(
            Map.of(RunAgentTool.AGENT, AGENT_PARAMETER, RunAgentTool.MESSAGE, MESSAGE_PARAMETER)));

    static final ToolDefinition DEFINITION_IN_SESSIONS = new ToolDefinition(NAME,
            DESCRIPTION + RunAgentTool.CONTINUING, parameters(Map.of(RunAgentTool.AGENT, AGENT_PARAMETER,
                    RunAgentTool.MESSAGE, MESSAGE_PARAMETER, RunAgentTool.SESSION, RunAgentTool.SESSION_PARAMETER)));

    private final RunAgentTool single;

    RunAgentsTool(RunAgentTool single) {
        this.single = single;
    }

    @Override
    public ToolDefinition definition() {
        return single.inSessions() ? DEFINITION_IN_SESSIONS : DEFINITION;
    }

    /** Each task runs as {@code run_agent} runs one. */
    @Override
    public boolean needsApproval() {
        return single.needsApproval();
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        if (!(call.arguments().get(TASKS) instanceof List<?> tasks) || tasks.isEmpty()) {
            return ToolOutput.failed("Error: " + NAME + " needs at least one task");
        }
        // Every task is checked before any runs: a batch runs whole or not at all.
        try {
            List<AgentTask> agentTasks = new ArrayList<>();
            for (Object task : tasks) {
                agentTasks.add(single.agentTask(task instanceof Map<?, ?> named ? named : Map.of(), false));
            }
            return new ToolOutput.Delegated(agentTasks);
        } catch (IllegalArgumentException e) {
            return ToolOutput.failed("Error: " + e.getMessage());
        }
    }

    private static Map<String, Object> parameters(Map<String, Object> taskProperties) {
        return Map.of(
                "type", "object",
                "properties", Map.of(TASKS, Map.of(
                        "type", "array",
                        "description", TASKS_DESCRIPTION,
                        "items", Map.of(
                                "type", "object",
                                "properties", taskProperties,
                                "required", List.of(RunAgentTool.AGENT, RunAgentTool.MESSAGE)))),
                "required", List.of(TASKS));
    }
}
