package ai.mindconnect.agent.tool.domain;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Per-invocation context passed to a {@link ToolFactory} when resolving a
 * concrete tool for one agent call: whose call it is, in which
 * session and agent it happens, and where on disk that session works.
 *
 * <p>Session and agent are optional — a tool resolved for the catalog or a
 * test bench has neither.
 *
 * @param userId                who is chatting; empty for the installation's own runs
 * @param sessionId             the session; empty when a tool is resolved outside one
 * @param agentId               the agent whose binding is resolved; empty under the same conditions
 * @param rootSessionId         the chat at the top of the session's sub-agent chain — the one the
 *                              user sees and attaches files to; the session itself when it is no
 *                              sub-agent's, empty without a session
 * @param workingDirectory      the session's working directory — the directory the user is "in",
 *                              as an absolute path — or empty when the session has none. A
 *                              file-rooted tool treats it as its base directory ahead of any
 *                              configured default
 * @param additionalDirectories further directories the session may reach by absolute path, beside
 *                              the working directory; empty when none
 */
public record ToolCallScope(
        Optional<UserId> userId,
        Optional<SessionId> sessionId,
        Optional<AgentId> agentId,
        Optional<SessionId> rootSessionId,
        Optional<Path> workingDirectory,
        List<Path> additionalDirectories
) {

    /** Nobody's call, outside any session: the installation resolving a tool for itself. */
    public static final ToolCallScope NONE = new ToolCallScope(Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), List.of());

    public ToolCallScope {
        additionalDirectories = List.copyOf(additionalDirectories);
    }

    /** A scope with no session and no agent — resolving a tool to look at it, not to run it. */
    public static ToolCallScope detached(UserId userId) {
        return new ToolCallScope(Optional.of(userId), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), List.of());
    }

    /** The session's part of a scope, the session its own root, with no working directory. */
    public static ToolCallScope ofSession(UserId userId, SessionId sessionId) {
        return ofSession(userId, sessionId, Optional.empty(), List.of());
    }

    /** The session's part of a scope, the session its own root — what a registry fills the agent in on per tool. */
    public static ToolCallScope ofSession(UserId userId, SessionId sessionId, Optional<Path> workingDirectory,
                                          List<Path> additionalDirectories) {
        return new ToolCallScope(Optional.of(userId), Optional.of(sessionId), Optional.empty(), Optional.of(sessionId),
                workingDirectory, additionalDirectories);
    }

    /** This scope for one agent's tool. */
    public ToolCallScope forAgent(AgentId agentId) {
        return new ToolCallScope(userId, sessionId, Optional.of(agentId), rootSessionId, workingDirectory,
                additionalDirectories);
    }

    public boolean inSession() {
        return sessionId.isPresent();
    }

    /**
     * Where a file-rooted tool may go in this scope: the working directory
     * as the base when the session has one, else {@code fallbackBase}; the
     * additional directories either way.
     */
    public FileRoots fileRoots(String fallbackBase) {
        return new FileRoots(workingDirectory.orElse(Path.of(fallbackBase)), additionalDirectories);
    }
}
