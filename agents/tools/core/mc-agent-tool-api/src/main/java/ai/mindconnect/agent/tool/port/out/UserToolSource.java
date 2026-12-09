package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.List;

/**
 * The tools a user keeps in their own account, laid over what an agent lists.
 *
 * <p>The person's layer below the agent's list: a binding for a tool the agent
 * does not list <em>adds</em> it, a binding for one it does <em>overrides</em> it.
 *
 * <p>Applies only to the agent a user is chatting with. A sub-agent keeps the
 * tools its definition gives it: somebody curated that list for a narrow job.
 * The user's connections do follow it, because {@link ToolCallScope#userId()}
 * is the same all the way down the chain.
 *
 * <p>A user cannot switch on what the installation switched off (a disabled
 * tool does not resolve), and {@code needsApproval} may be tightened by any
 * layer and relaxed by none.
 */
public interface UserToolSource {

    /**
     * {@code agentRefs} with this user's own applied: their additions
     * appended, their overrides laid over, the ones they switched off removed.
     *
     * @param userId    whose account; null for work on nobody's behalf — then
     *                  {@code agentRefs} comes back untouched
     * @param agentId   the agent being resolved; a user binding may name one
     *                  agent or all of them
     * @param agentRefs what the agent lists, already including what
     *                  {@code tool_search} activated
     */
    List<ToolBinding> apply(UserId userId, AgentId agentId, List<ToolBinding> agentRefs);

    /** Nobody keeps tools of their own. */
    static UserToolSource none() {
        return (userId, agentId, agentRefs) -> agentRefs;
    }
}
