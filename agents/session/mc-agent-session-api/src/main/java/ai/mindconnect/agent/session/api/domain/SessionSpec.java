package ai.mindconnect.agent.session.api.domain;

import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

import java.util.Map;
import java.util.Objects;

/**
 * What the caller decides about a new session; the id and the time are the
 * runtime's. See {@link Session} for what each part is.
 *
 * @param agent the agent that answers in the session; a session without
 *              one could not run a turn, so there is none
 */
public record SessionSpec(
        UserId userId,
        SessionId parentId,
        AgentDefinition agent,
        Map<String, Object> metadata
) {

    public SessionSpec {
        Objects.requireNonNull(agent, "a session needs an agent");
        metadata = Map.copyOf(metadata);
    }

    /**
     * The one user of a program that has no users of its own — a library user, a demo, a
     * command line. A session belongs to a user: the stores keep and list sessions by it. The
     * scope a turn runs in stays without a user all the same, as {@code Scope.local()} has none.
     */
    public static final UserId LOCAL_USER = UserId.of("local");

    /** A session of its own for the user, with no parent and no metadata. */
    public static SessionSpec of(UserId userId, AgentDefinition agent) {
        return new SessionSpec(userId, null, agent, Map.of());
    }

    /** A session for a program that has no users: one of {@link #LOCAL_USER}, with no parent and no metadata. */
    public static SessionSpec of(AgentDefinition agent) {
        return of(LOCAL_USER, agent);
    }
}
