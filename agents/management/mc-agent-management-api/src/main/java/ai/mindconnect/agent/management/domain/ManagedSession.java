package ai.mindconnect.agent.management.domain;

import ai.mindconnect.agent.AgentId;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.session.domain.Session;

/**
 * A session as a list of sessions shows it and an operator handles it. The
 * runtime's own {@code Session} is what a turn needs — whose it is, the
 * agent, metadata it does not read; this is the same session with what a
 * person looks at spelled out.
 *
 * <p>Title and type are kept in the session's metadata under the keys named
 * here, the directories under {@code Session}'s, so whoever opens a session
 * through the runtime can set them from the start.
 *
 * @param parentId  the session this one stands under; empty at the top
 * @param agent     the agent the session runs on; empty for a session
 *                  whose turns each bring their own
 * @param title     empty until one was found or given
 * @param type      what kind of session it is, for a client that keeps
 *                  several kinds apart; {@link #CHAT} unless it says otherwise
 * @param metadata  everything the session's metadata holds, the entries
 *                  spelled out above included: where a user interface keeps
 *                  what it alone knows about a session, under keys of its own
 */
public record ManagedSession(
        SessionId id,
        UserId userId,
        Optional<SessionId> parentId,
        Optional<SessionAgent> agent,
        Optional<String> title,
        String type,
        Status status,
        SessionDirectories directories,
        Instant createdAt,
        Map<String, Object> metadata
) {

    public ManagedSession {
        metadata = Map.copyOf(metadata);
    }

    /** Metadata key of a session's title. */
    public static final String TITLE = "title";
    /** Metadata key of a session's type. */
    public static final String TYPE = "type";

    /**
     * Metadata key of the stored agent a session was opened with: its
     * {@link AgentId}. Absent for a session whose agent is kept nowhere
     * else — one made for this session alone.
     */
    public static final String AGENT_ID = "agentId";

    /** Metadata of a session: {@link #REF} for one that refers to the managed agent under {@link #AGENT_ID}. */
    public static final String AGENT = "agent";
    public static final String REF = "ref";
    public static final String OWN = "own";

    /** The type of a session that names none: a conversation with a person. */
    public static final String CHAT = "chat";

    /**
     * Metadata key of the files attached to a session: a list of entries
     * with the fields of a {@link SessionAttachment}. What tells a model
     * about them reads the same entry.
     */
    public static final String ATTACHMENTS = "attachedFiles";

    /** The files attached to the session, in the order they were attached. */
    public List<SessionAttachment> attachments() {
        if (!(metadata.get(ATTACHMENTS) instanceof List<?> stored)) {
            return List.of();
        }
        return stored.stream()
                .filter(Map.class::isInstance)
                .map(entry -> (Map<?, ?>) entry)
                .map(entry -> new SessionAttachment(
                        entry.get("id") instanceof String id ? Optional.of(id) : Optional.empty(),
                        String.valueOf(entry.get("name")),
                        entry.get("mediaType") instanceof String mediaType ? Optional.of(mediaType) : Optional.empty(),
                        entry.get("sizeBytes") instanceof Number size ? size.longValue() : 0,
                        entry.get("path") instanceof String path ? Optional.of(path) : Optional.empty()))
                .toList();
    }

    /**
     * Whether {@code user} started this session. The one rule every session-addressed endpoint
     * asks before it hands anything out, since a session id is not a secret; a session without
     * an owner belongs to nobody.
     */
    public boolean isOwnedBy(UserId user) {
        return user != null && userId != null && user.value().equals(userId.value());
    }

    public Optional<AgentId> agentId() {
        return metadata.get(AGENT_ID) instanceof String id ? Optional.of(AgentId.of(id)) : Optional.empty();
    }

    /** The name its caller knows this sub-agent session by, as {@code Session.subAgentSessionName()} reads it; empty for any other session. */
    public Optional<String> subAgentSessionName() {
        return metadata.get(Session.SUB_AGENT_SESSION_NAME) instanceof String name && !name.isBlank()
                ? Optional.of(name) : Optional.empty();
    }

    /**
     * Metadata key of the status a session at the top of its tree was last found in: the name of
     * a {@link Status}, absent for {@link Status#IDLE}. Kept so a list of sessions reads it
     * without asking every session's turns; reading one session finds it anew.
     */
    public static final String STATUS = "status";

    /**
     * What goes on in a session and the sessions beneath it right now: whether anything in its
     * tree waits for an answer, else whether a turn of it runs. A list of sessions shows the
     * status last found and kept under {@link #STATUS}; reading one session finds it anew. The
     * names are kept, so they stay as they are.
     *
     * <p>Not the session API's {@code SessionStatus}, on purpose: that one tells a program whether
     * it can stop waiting, so work that goes on outweighs a question; this one tells a person who
     * the session waits for, so a question outweighs work that goes on elsewhere in the tree, and it
     * says which kind of question. How the loop's outcome, the turn status and both session statuses
     * map onto each other is told on the loop's {@code TurnOutcome.Status}.
     */
    public enum Status {
        /** No turn runs, nothing waits for an answer. */
        IDLE,
        /** A turn runs, or waits for its tools or its turn. */
        BUSY,
        /** A tool call in the session or a session beneath it waits for an approval. */
        NEEDS_APPROVAL,
        /** The session or a session beneath it asked the user something and waits for the answer. */
        NEEDS_INPUT;

        /**
         * Who the session waits for when these interruptions are open in its tree: an approval comes
         * first, then any other question; empty when nothing is open.
         */
        public static Optional<Status> waitingFor(List<Interruption> open) {
            if (open.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(open.stream().anyMatch(asked -> asked.toolApproval().isPresent())
                    ? NEEDS_APPROVAL : NEEDS_INPUT);
        }
    }
}
