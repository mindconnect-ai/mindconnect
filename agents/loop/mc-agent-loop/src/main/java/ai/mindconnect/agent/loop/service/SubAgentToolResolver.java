package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Sub-agents as a capability: {@code run_agent} hands one task to an agent,
 * {@code run_agents} several at once, {@code list_agents} tells who there is.
 * The tools only name agent and task; a loop runs the agent through its
 * {@code AgentRunner}, a session as a turn in a session of its own.
 *
 * <p>One tool with the agent as a parameter and not a tool per agent: the
 * model learns once what delegating is, and the list of tools stays the same
 * when an agent comes or goes. Nothing is offered while there is no agent.
 *
 * <p>Where agents run in sessions, a task may name its sub-agent's session
 * and the descriptions say how to continue one ({@code send_to_agent}, a tool
 * of the session level); a loop keeps no sessions and offers neither.
 */
public final class SubAgentToolResolver implements ToolResolver {

    /**
     * The key in an agent's metadata saying where it comes from, in words a
     * model reads — {@code this project}, say; {@code list_agents} shows it
     * beside the name, so the model can tell a project's own agent from one
     * that is always there.
     */
    public static final String ORIGIN = "origin";

    private final AgentResolver agentResolver;
    private final RunAgentTool single;
    private final List<Tool> tools;

    /**
     * @param agentResolver the agents the caller may hand a task to
     * @param inSessions    whether the caller runs agents in sessions, which are named and can be
     *                      continued: {@code true} on the session level, {@code false} in a loop
     */
    public SubAgentToolResolver(AgentResolver agentResolver, boolean inSessions) {
        this.agentResolver = agentResolver;
        this.single = new RunAgentTool(agentResolver, inSessions);
        this.tools = List.of(single, new RunAgentsTool(single), new ListAgentsTool(agentResolver));
    }

    /**
     * The tools as a catalog lists them: as an agent in a session gets them, for no caller, so
     * without the names of agents.
     */
    public static List<ToolDefinition> catalogued() {
        return List.of(RunAgentTool.DEFINITION_IN_SESSIONS, RunAgentsTool.DEFINITION_IN_SESSIONS,
                ListAgentsTool.DEFINITION);
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return agentResolver.all().isEmpty() ? List.of() : tools.stream().map(Tool::definition).toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return tools.stream().filter(tool -> tool.definition().name().equals(name)).findFirst();
    }
}
