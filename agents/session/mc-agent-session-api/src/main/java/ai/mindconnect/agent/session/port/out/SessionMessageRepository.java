package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;

/**
 * The messages of the sessions, each session's in the order they were
 * appended. A session's messages are the agent's working memory, not a
 * conversation people read, so they are kept apart from the message
 * repository.
 *
 * <p>Ids are kept: every message comes with one, and moving a session from
 * another store leaves every reference to its messages intact.
 *
 * <p>A store of one's own writes five methods; {@link #deleteBySession} is
 * {@link #deleteRange} over every place, and a store that removes a session's
 * messages in one go overrides it. The places are the repository's to give:
 * each append takes the next ones, as one step per session, and a place once
 * given — appended, restored, then removed — is never given again.
 */
public interface SessionMessageRepository {

    /** The session's messages with their places, in any order; empty for a session that has none. */
    List<StoredMessage> findBySession(SessionId session);

    /**
     * Appends the messages, each with its id, as one write and returns them
     * as stored: each at the next place, with the time it was stored.
     */
    List<StoredMessage> append(SessionId session, List<TurnMessage> messages);

    /**
     * Stores messages as another store kept them, each at its place and time,
     * for moving a session here. A place taken this way is not given again.
     */
    void restore(SessionId session, List<StoredMessage> messages);

    /** Replaces one message by what {@code change} makes of it; empty if the session has no such message. */
    Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change);

    /** Removes the messages whose place lies between both, included; how many were removed. */
    int deleteRange(SessionId session, long from, long to);

    /** Removes every message of the session. */
    default void deleteBySession(SessionId session) {
        deleteRange(session, Long.MIN_VALUE, Long.MAX_VALUE);
    }
}
