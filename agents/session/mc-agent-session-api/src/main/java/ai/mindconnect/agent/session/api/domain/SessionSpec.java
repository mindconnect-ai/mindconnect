package ai.mindconnect.agent.session.api.domain;

import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the caller decides about a new session; the id and the time are the
 * runtime's. See {@link Session} for what each part is.
 *
 * @param parentId the session it is opened under; {@code null} for one of its own
 * @param agent    the agent that answers in the session. A session without
 *                 one could not run a turn, so {@code SessionService.open}
 *                 refuses a spec without one; only a spec for a session on a
 *                 stored agent names none ({@link #of(UserId)}), since the
 *                 session management takes the agent from where it is stored
 */
public record SessionSpec(
        UserId userId,
        SessionId parentId,
        AgentDefinition agent,
        Map<String, Object> metadata
) {

    public SessionSpec {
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
        Objects.requireNonNull(agent, "a session needs an agent");
        return new SessionSpec(userId, null, agent, Map.of());
    }

    /** A session for a program that has no users: one of {@link #LOCAL_USER}, with no parent and no metadata. */
    public static SessionSpec of(AgentDefinition agent) {
        return of(LOCAL_USER, agent);
    }

    /**
     * A session for the user that runs on a stored agent, which the session management names
     * when it opens the session ({@code SessionManagement.open(spec, agentId)}). The session
     * runtime opens no session from it: it has no agent to run.
     */
    public static SessionSpec of(UserId userId) {
        return new SessionSpec(userId, null, null, Map.of());
    }

    /**
     * This session opened under {@code parent}: it is found among the parent's children, heard
     * with it, and deleted with it.
     */
    public SessionSpec childOf(SessionId parent) {
        return new SessionSpec(userId, Objects.requireNonNull(parent, "parent"), agent, metadata);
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
