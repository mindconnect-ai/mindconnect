package ai.mindconnect.agent.session.api.domain;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * What the session level keeps in an agent's metadata beside what the loop keeps there: whether
 * other agents may call it, its sub-agents and skills as whole lists, and which of its tool
 * entries ask before they run. The loop's own entries and their readers are on
 * {@link AgentDefinition}; these are the session's, read the same way wherever an agent is shown
 * or stored.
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
    public static final String NEEDS_APPROVAL = "needsApproval";

    private AgentMetadata() {
    }

    /** Whether other agents may call this one. */
    public static boolean callable(AgentDefinition agent) {
        return !Boolean.FALSE.equals(agent.metadata().get(CALLABLE));
    }

    /** The agent, callable by others or not. Absent means callable, and most agents are: only "no" is written down. */
    public static AgentDefinition withCallable(AgentDefinition agent, boolean callable) {
        return agent.with(CALLABLE, callable ? null : false);
    }

    /** The agent with exactly these as the agents it may hand a task to, where the loop's own adds to them. */
    public static AgentDefinition withSubAgents(AgentDefinition agent, List<String> names) {
        return agent.with(AgentDefinition.SUB_AGENT, List.copyOf(names));
    }

    /** The agent with every skill in reach, also the ones added later: no entry at all. */
    public static AgentDefinition withEverySkill(AgentDefinition agent) {
        return agent.with(AgentDefinition.SKILL, null);
    }

    /** The agent with exactly these skills in reach, where the loop's own adds to them; an empty list is none. */
    public static AgentDefinition withSkills(AgentDefinition agent, List<String> names) {
        return agent.with(AgentDefinition.SKILL, List.copyOf(names));
    }
}
