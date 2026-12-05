package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;

/**
 * The messages of the sessions, each session's in the order they were
 * appended. A session's messages are the agent's working memory, not a
 * conversation people read; the sessions themselves, and their waiting
 * steering messages, are kept by the {@link SessionRepository}.
 *
 * <p>Ids are kept: every message comes with one, and moving a session from
 * another store leaves every reference to its messages intact.
 *
 * <p>A store of one's own writes six methods; {@link #deleteBySession} is
 * {@link #deleteRange} over every sequence, and a store that removes a
 * session's messages in one go overrides it. The sequence is the
 * repository's to give: each append takes the next numbers, as one step per
 * session, and a sequence number once given — appended, restored, then
 * removed — is never given again.
 */
public interface SessionMessageRepository {

    /** The session's messages with their sequence, in any order; empty for a session that has none. */
    List<StoredMessage> findBySession(SessionId session);

    /**
     * What one turn wrote into the session, with the sequence, in any order: the messages that name
     * the turn ({@link TurnMessage#turnId()}); empty for a turn that wrote nothing. Read on every
     * step of a turn, so a store finds them without reading the rest of the session.
     */
    List<StoredMessage> findByTurn(SessionId session, TurnId turn);

    /**
     * Appends the messages, each with its id, as one write and returns them
     * as stored: each at the next sequence, with the time it was stored.
     */
    List<StoredMessage> append(SessionId session, List<TurnMessage> messages);

    /**
     * Stores messages as another store kept them, each at its sequence and
     * time, for moving a session here. A sequence taken this way is not given again.
     */
    void restore(SessionId session, List<StoredMessage> messages);

    /**
     * Replaces one message by what {@code change} makes of it and returns it as it then stands;
     * empty if the session has no such message. Reading, changing and writing that message are
     * one step: {@code change} is handed the message as stored at that moment, and of two updates
     * of one message made at once — by two threads, two processes — the second is handed what the
     * first wrote. {@code change} has no effect beyond what it returns, and a repository that
     * tries the step again runs it again. The answers to what a session's calls ask rely on it:
     * the first one written is the one that counts.
     */
    Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change);

    /** Removes the messages whose sequence lies between both, included; how many were removed. */
    int deleteRange(SessionId session, long from, long to);

    /** Removes every message of the session. */
    default void deleteBySession(SessionId session) {
        deleteRange(session, Long.MIN_VALUE, Long.MAX_VALUE);
    }
}
