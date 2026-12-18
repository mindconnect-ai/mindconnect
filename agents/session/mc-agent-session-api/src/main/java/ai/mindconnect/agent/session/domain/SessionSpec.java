package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What the caller decides about a new session; the id and the time are the
 * runtime's. See {@link Session} for what each part is.
 *
 * @param parentId the session it is opened under; empty for one of its own
 * @param agent    the agent that answers in the session: a session without one
 *                 could not run a turn, so there is no spec without one
 * @param source   the session whose conversation the new one starts with, for a fork
 *                 ({@link #forkOf}); empty for a session that starts with nothing said
 */
public record SessionSpec(
        UserId userId,
        Optional<SessionId> parentId,
        AgentDefinition agent,
        Map<String, Object> metadata,
        Optional<SessionId> source
) {

    public SessionSpec {
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(source, "source");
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
        return new SessionSpec(userId, Optional.empty(), agent, Map.of(), Optional.empty());
    }

    /** A session for a program that has no users: one of {@link #LOCAL_USER}, with no parent and no metadata. */
    public static SessionSpec of(AgentDefinition agent) {
        return of(LOCAL_USER, agent);
    }

    /**
     * This spec for {@code user}, the user the current work runs for, where the spec names nobody or the
     * program's {@link #LOCAL_USER}: a session opened by a request is its user's. Unchanged for no user — the
     * system's work opens what it asked for — and for a spec that names a user of its own.
     */
    public SessionSpec onBehalfOf(UserId user) {
        if (user == null || (userId != null && !LOCAL_USER.equals(userId))) {
            return this;
        }
        return new SessionSpec(user, parentId, agent, metadata, source);
    }

    /**
     * A fork of {@code source}: a session of the same user, agent and metadata, such as the working
     * directory, under the same parent, that starts with everything said so far in {@code source}
     * and goes on on its own. The names of the source's sub-agent sessions stay behind, since the
     * fork cannot reach those sessions and names its own. {@code forkOf(source).childOf(source.id())}
     * opens it under its source instead, where it is heard and deleted with it.
     */
    public static SessionSpec forkOf(Session source) {
        return new SessionSpec(source.userId(), source.parentId(), source.agent(),
                source.withoutMetadata(Session.SUB_AGENT_SESSION_NAMES).metadata(), Optional.of(source.id()));
    }

    /**
     * This session opened under {@code parent}: it is found among the parent's children, heard
     * with it, and deleted with it.
     */
    public SessionSpec childOf(SessionId parent) {
        return new SessionSpec(userId, Optional.of(parent), agent, metadata, source);
    }

    /** Where this session's tools work, as its metadata says. */
    public SessionDirectories directories() {
        return Session.directoriesOf(metadata);
    }

    /**
     * This session working in {@code directory}: its tools work there and what the directory
     * brings — instructions, skills, agents — is read from there, by whichever plugin reads it.
     * Further directories it was given stay.
     */
    public SessionSpec inDirectory(Path directory) {
        return withDirectories(directories().withWorkingDirectory(Optional.of(directory)));
    }

    /**
     * This session working in these directories, kept in the metadata under
     * {@link Session#WORKING_DIRECTORY} and {@link Session#ADDITIONAL_DIRECTORIES}.
     */
    public SessionSpec withDirectories(SessionDirectories directories) {
        Map<String, Object> changed = new HashMap<>(metadata);
        Session.metadataOf(directories).forEach((key, value) -> {
            if (value == null) {
                changed.remove(key);
            } else {
                changed.put(key, value);
            }
        });
        return new SessionSpec(userId, parentId, agent, changed, source);
    }

    /** This session with one entry of metadata more, or changed, such as what kind of session it is. */
    public SessionSpec withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.put(key, value);
        return new SessionSpec(userId, parentId, agent, changed, source);
    }
}
