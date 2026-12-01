package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.UserId;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A conversation that can be continued. Data only: there is no handle to
 * hold, every call on the runtime names the session by its id.
 *
 * @param parentId      the session this one was opened under — a sub-agent's
 *                      session under its caller's; empty at the root
 * @param agent         the agent that answers in the session, whole and as
 *                      it was when the session got it — a definition
 *                      changed since does not reach the session by itself.
 *                      A turn runs as the agent the session has when the
 *                      turn is accepted. Its model settings are the
 *                      session's: there is no other place for them
 * @param metadata      what an implementation or a plugin needs to know
 *                      about the session and the runtime does not — a
 *                      harness keeps the working directory here, the title
 *                      plugin the title. Not the namespace: the same
 *                      session id may exist in several
 */
public record Session(
        SessionId id,
        UserId userId,
        Optional<SessionId> parentId,
        AgentDefinition agent,
        Map<String, Object> metadata,
        Instant createdAt
) {
    /**
     * The key in a sub-agent's session metadata that names the tool call
     * that opened it: whoever shows a conversation finds under a call the
     * sessions of the agents it ran.
     */
    public static final String PARENT_TOOL_CALL_ID = "parentToolCallId";

    /**
     * The key in a sub-agent's session metadata for the name its caller
     * knows it by, such as {@code researcher-1}: unique among the caller's
     * sub-agent sessions, so a model addresses the session without handling
     * its id.
     */
    public static final String SUB_AGENT_SESSION_NAME = "subAgentSessionName";

    /**
     * The key in a caller's session metadata for the names its sub-agent
     * sessions have taken, a list: claimed in one step on the caller's
     * session, so that two calls running side by side never give two
     * sessions the same name.
     */
    public static final String SUB_AGENT_SESSION_NAMES = "subAgentSessionNames";

    /**
     * The key in a session's metadata for the directory its tools work in, as
     * a path: a file tool's base, where a project's instructions, skills and
     * agents are read from. A session without it works where its runtime says.
     */
    public static final String WORKING_DIRECTORY = "workingDirectory";

    /** The key in a session's metadata for the further directories its tools may reach: a list of paths. */
    public static final String ADDITIONAL_DIRECTORIES = "additionalDirectories";

    public Session {
        metadata = Map.copyOf(metadata);
    }

    /** The name its caller knows this sub-agent session by ({@link #SUB_AGENT_SESSION_NAME}); empty for any other session. */
    public Optional<String> subAgentSessionName() {
        return metadata.get(SUB_AGENT_SESSION_NAME) instanceof String name && !name.isBlank()
                ? Optional.of(name) : Optional.empty();
    }

    /** Where the session's tools work, as its metadata says. */
    public SessionDirectories directories() {
        return directoriesOf(metadata);
    }

    /**
     * The directories {@code metadata} names under {@link #WORKING_DIRECTORY} and
     * {@link #ADDITIONAL_DIRECTORIES}; an entry that is no path on this machine is left out, as
     * metadata is written by whoever opened the session.
     */
    static SessionDirectories directoriesOf(Map<String, Object> metadata) {
        Optional<Path> working = metadata.get(WORKING_DIRECTORY) instanceof String directory
                ? path(directory) : Optional.empty();
        List<Path> additional = metadata.get(ADDITIONAL_DIRECTORIES) instanceof List<?> directories
                ? directories.stream().map(String::valueOf).map(Session::path).flatMap(Optional::stream).toList()
                : List.of();
        return new SessionDirectories(working, additional);
    }

    /** {@code directories} as the metadata entries {@link #directoriesOf} reads; {@code null} for an absent entry. */
    static Map<String, Object> metadataOf(SessionDirectories directories) {
        Map<String, Object> entries = new HashMap<>();
        entries.put(WORKING_DIRECTORY, directories.workingDirectory().map(Path::toString).orElse(null));
        entries.put(ADDITIONAL_DIRECTORIES, directories.additionalDirectories().isEmpty() ? null
                : directories.additionalDirectories().stream().map(Path::toString).toList());
        return entries;
    }

    private static Optional<Path> path(String directory) {
        if (directory.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(directory));
        } catch (InvalidPathException noPath) {
            return Optional.empty();
        }
    }

    /** This session without that entry in its metadata; the same session when it has none. */
    public Session withoutMetadata(String key) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.remove(key);
        return new Session(id, userId, parentId, agent, changed, createdAt);
    }

    /** This session with another agent for the turns that bring none. */
    public Session withAgent(AgentDefinition agent) {
        return new Session(id, userId, parentId, agent, metadata, createdAt);
    }

    /** This session with one more entry in its metadata, or another value for one it has. */
    public Session withMetadata(String key, Object value) {
        Map<String, Object> changed = new HashMap<>(metadata);
        changed.put(key, value);
        return new Session(id, userId, parentId, agent, changed, createdAt);
    }
}
