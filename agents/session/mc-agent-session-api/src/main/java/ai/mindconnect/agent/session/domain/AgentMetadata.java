package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * What the session level keeps in an agent's metadata beside what the loop keeps there: whether
 * other agents may call it, and which of its tool entries ask before they run. The loop's own —
 * sub-agents and skills — are read and set on {@link AgentDefinition}; these are the session's,
 * read the same way wherever an agent is shown or stored.
 */
public final class AgentMetadata {

    /**
     * The key in an agent's metadata saying whether other agents may call
     * it. {@code false} is for agents the host calls on its own, like a title
     * generator: no agent is offered them as a sub-agent and a call to them is
     * refused. Absent means yes.
     */
    public static final String CALLABLE = "callableByAgents";

    /**
     * The key in the metadata of an agent's tool entry that says a call of
     * this tool by this agent has to be approved: {@code true}. It makes an
     * allowed tool ask; a tool a rule denies stays denied.
     */
    public static final String NEEDS_APPROVAL = ToolBinding.NEEDS_APPROVAL;

    private AgentMetadata() {
    }

    /** Whether other agents may call this one. */
    public static boolean callable(AgentDefinition agent) {
        return !Boolean.FALSE.equals(agent.metadata().get(CALLABLE));
    }

    /** The agent, callable by others or not. Absent means callable, and most agents are: only "no" is written down. */
    public static AgentDefinition withCallable(AgentDefinition agent, boolean callable) {
        return agent.withMetadata(CALLABLE, callable ? null : false);
    }
}
