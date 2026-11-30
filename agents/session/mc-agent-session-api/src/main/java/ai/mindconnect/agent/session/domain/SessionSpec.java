package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What the caller decides about a new session; the id and the time are the
 * runtime's. See {@link Session} for what each part is.
 *
 * @param parentId the session it is opened under; empty for one of its own
 * @param agent    the agent that answers in the session: a session without one
 *                 could not run a turn, so there is no spec without one. A
 *                 session on a stored agent starts from the spec the session
 *                 management makes for it ({@code SessionManagement.specOn})
 */
public record SessionSpec(
        UserId userId,
        Optional<SessionId> parentId,
        AgentDefinition agent,
        Map<String, Object> metadata
) {

    public SessionSpec {
        Objects.requireNonNull(parentId, "parentId");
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
        return new SessionSpec(userId, Optional.empty(), agent, Map.of());
    }

    /** A session for a program that has no users: one of {@link #LOCAL_USER}, with no parent and no metadata. */
    public static SessionSpec of(AgentDefinition agent) {
        return of(LOCAL_USER, agent);
    }

    /**
     * This session opened under {@code parent}: it is found among the parent's children, heard
     * with it, and deleted with it.
     */
    public SessionSpec childOf(SessionId parent) {
        return new SessionSpec(userId, Optional.of(parent), agent, metadata);
    }

    /**
     * This session working in {@code directory}: its tools work there and what the directory
     * brings — instructions, skills, agents — is read from there, by whichever plugin reads it.
     * Kept in the metadata under {@link Session#WORKING_DIRECTORY}.
     */
    public SessionSpec inDirectory(Path directory) {
        return withMetadata(Session.WORKING_DIRECTORY, directory.toString());
    }

    /**
     * Further directories this session's tools may reach beside the one it works in. Kept in the
     * metadata under {@link Session#ADDITIONAL_DIRECTORIES}.
     */
    public SessionSpec withAdditionalDirectories(List<Path> directories) {
        return withMetadata(Session.ADDITIONAL_DIRECTORIES,
                directories.stream().map(Path::toString).toList());
    }

    /** This session with one entry of metadata more, or changed, such as what kind of session it is. */
    public SessionSpec withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.put(key, value);
        return new SessionSpec(userId, parentId, agent, changed);
    }
}
