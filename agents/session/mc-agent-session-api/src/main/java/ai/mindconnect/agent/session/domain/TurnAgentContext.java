package ai.mindconnect.agent.session.domain;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * What {@link SessionHook#TURN_AGENT} is told of the session a turn is accepted in: enough to settle the agent the
 * turn runs as, and no more. It may grow a component in a minor release; build it with {@link #of}.
 *
 * @param sessionId the session
 * @param userId    whose session it is; {@code null} for a session of nobody in particular
 * @param parentId  the session it was opened under — a sub-agent's — or empty for one a user chats in
 * @param agent     the session's agent, before any hook laid something over it; {@code null} for a session
 *                  without one
 */
public record TurnAgentContext(SessionId sessionId, UserId userId, Optional<SessionId> parentId,
                               AgentDefinition agent) {

    public static TurnAgentContext of(Session session) {
        return new TurnAgentContext(session.id(), session.userId(), session.parentId(), session.agent());
    }
}
