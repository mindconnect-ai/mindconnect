package ai.mindconnect.agent.session.api.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;

/**
 * Sub-agents a session brings with it, beside the ones its agents name: any
 * agent in the session may call them without naming them, and is offered the
 * sub-agent tools for them, because they come with the session it is working
 * in. The agents a project keeps in its directory — a reviewer that knows this
 * codebase's rules — are the example. A source sets {@code SubAgentToolResolver.ORIGIN} on the agents it
 * returns, so the list of sub-agents a caller may call can say where each
 * one comes from.
 *
 * <p>What makes that safe is the source's to keep: such a sub-agent may never
 * do more than the agent calling it, or opening someone else's repository
 * would hand it tools the caller was never given.
 */
public interface SessionSubAgentSource {

    /**
     * @param caller the agent that would hand them a task; what they may do
     *               is cut from what it may do
     * @return the session's sub-agents, none when it brings none
     */
    List<AgentDefinition> subAgents(AgentDefinition caller, Session session);
}
