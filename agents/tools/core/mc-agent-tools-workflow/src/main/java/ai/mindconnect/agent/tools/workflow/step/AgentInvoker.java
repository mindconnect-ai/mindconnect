package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import java.util.Map;

/**
 * The seam between the workflow engine and the agent runtime, implemented by
 * the host; steps reach it through {@link AgentInvokers} because the
 * ServiceLoader creates them, with nothing handed in.
 */
public interface AgentInvoker {

    /**
     * One full chat turn in a fresh session, the agent's final answer returned.
     * {@code caller} is {@code null} when the run was started for nobody in particular.
     *
     * @throws RuntimeException when the agent doesn't exist or the turn fails
     */
    String call(String agentName, String message, ToolCallScope caller);

    /**
     * One full chat turn, as {@link #call}, with an agent the step defines itself — see
     * {@code AgentCallData#getAgentSpec()} for the shape of {@code spec}. The agent is part of the session
     * only: nothing is stored, and a stored agent of the same name stays as it is. {@code id} names the
     * agent the same in every run of the step, for what tools keep per agent.
     * Optional capability: the default throws.
     */
    default String callInline(Map<String, Object> spec, AgentId id, String message, ToolCallScope caller) {
        throw new UnsupportedOperationException("This runtime does not support inline agent specs");
    }
}
