package ai.mindconnect.agent.tools.workflow.step;

/**
 * Process-wide holder for the {@link AgentInvoker}: steps built by the
 * ServiceLoader have no other way to reach the host's invoker.
 */
public final class AgentInvokers {

    private static volatile AgentInvoker invoker;

    private AgentInvokers() {}

    public static void set(AgentInvoker value) {
        invoker = value;
    }

    /** For tests. */
    public static void clear() {
        invoker = null;
    }

    /** The current invoker, or a descriptive failure when none is published. */
    static AgentInvoker require() {
        AgentInvoker current = invoker;
        if (current == null) {
            throw new IllegalStateException(
                    "No AgentInvoker is available — agent-call steps need the agent runtime "
                    + "(is this workflow running inside an agent host application?)");
        }
        return current;
    }
}
