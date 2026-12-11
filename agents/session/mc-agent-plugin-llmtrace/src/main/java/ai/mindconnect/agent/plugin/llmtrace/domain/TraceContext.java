package ai.mindconnect.agent.plugin.llmtrace.domain;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * Identifies the agent-runtime context that issued an LLM call: which
 * session, turn, and (for sub-agents) which parent turn.
 *
 * @param turnId        the turn that made the call
 * @param parentTurnId  null for top-level turns; set for sub-agent turns,
 *                      pointing at the parent turn that spawned this one
 * @param depth         0 for top-level, 1+ for sub-agents
 * @param agentName     display name of the agent issuing the call, for UI
 */
public record TraceContext(
        SessionId sessionId,
        TurnId turnId,
        TurnId parentTurnId,
        int depth,
        String agentName
) {

}
