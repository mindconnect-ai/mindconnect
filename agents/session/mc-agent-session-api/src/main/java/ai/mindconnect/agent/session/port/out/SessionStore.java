package ai.mindconnect.agent.session.port.out;

import ai.mindconnect.agent.loop.domain.TurnHistory;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.SessionId;

/**
 * Where sessions are kept, each with its messages — a session is the
 * conversation that can be continued, so the two are stored as one.
 *
 * <p>The runtime provides it, put together from a {@link SessionRepository}
 * and a {@link SessionMessageRepository}; plugins read and write sessions
 * through it. A program does not implement it: a store of one's own
 * implements the two repositories. Its verbs are theirs — {@code find…}
 * and {@code update} answer empty where they do, {@link #getSteering},
 * {@link #deleteRange} — and what it adds is done once for every
 * repository: a message gets its id before it is appended, a history comes
 * in the order of its sequence, and a change to the messages or steering of
 * a session that does not exist is refused.
 *
 * <p>Every message belongs to the turn that wrote it and says so in its
 * {@code turnId}. That and the metadata go in and come back unchanged: the
 * agent loop reads a turn's open tool calls, its rounds and their cost from
 * them.
 */
public interface SessionStore {

    /**
     * The metadata key of a message the model is no longer shown in full:
     * its value is the short text shown in its place. A store with a field
     * of its own for that keeps it there.
     */
    String COMPRESSED = "compressed";

    /**
     * Keeps a new session and returns it as kept.
     *
     * @throws IllegalStateException if a session of that id exists already
     */
    Session insert(Session session);

    Optional<Session> findById(SessionId sessionId);

    /**
     * Changes a session where it is kept and returns it as it then stands.
     * The store reads, applies the change and writes as one step, so two
     * plugins that each add something to the metadata do not overwrite each
     * other — which reading and saving on their own would. Empty when there is no such session.
     */
    Optional<Session> update(SessionId sessionId, UnaryOperator<Session> change);

    /** The session's messages, oldest first. */
    List<TurnMessage> findMessages(SessionId sessionId);

    /**
     * What one turn wrote into the session, oldest first: the user's
     * message that opened it, its tool calls and results, its answer —
     * read without the rest of the session.
     */
    List<TurnMessage> findMessages(SessionId sessionId, TurnId turnId);

    /** The session's messages with their sequence, oldest first. */
    List<StoredMessage> getHistory(SessionId sessionId);

    /** What one turn wrote into the session with the sequence and time, oldest first; read as {@link #findMessages(SessionId, TurnId)} is. */
    List<StoredMessage> getHistory(SessionId sessionId, TurnId turnId);

    /**
     * Removes the messages whose sequence lies between {@code from} and
     * {@code to}, both included — what undoing the end of a session means.
     *
     * @return how many were removed
     * @throws IllegalArgumentException if there is no such session
     */
    int deleteRange(SessionId sessionId, long from, long to);

    /** Removes every message of the session, before the session itself goes. */
    void deleteMessages(SessionId sessionId);

    /**
     * Copies what was said in one session into another, in one append, and returns the copies: every
     * turn, the last one only up to its first tool call without a result — a turn still under way
     * goes along with its user's message and the steps it has finished, never with what it does or
     * asks right now, since no model accepts a history that ends in an open call. The copies keep
     * their ids and the turn they were written in: they are the same messages, in another session.
     */
    default List<TurnMessage> copyMessages(SessionId from, SessionId to) {
        List<TurnMessage> said = findMessages(from);
        List<TurnMessage> lastTurn = TurnHistory.currentTurn(said);
        Set<String> open = TurnHistory.openToolCalls(lastTurn).stream().map(ToolCall::callId)
                .collect(Collectors.toSet());
        int cut = said.size() - lastTurn.size();
        while (cut < said.size() && said.get(cut).toolCalls().stream().noneMatch(call -> open.contains(call.callId()))) {
            cut++;
        }
        List<TurnMessage> whole = said.subList(0, cut);
        return whole.isEmpty() ? List.of() : append(to, whole);
    }

    /**
     * Appends the messages and returns them as stored, each with its id.
     * What comes in one call belongs together and is written together.
     */
    List<TurnMessage> append(SessionId sessionId, List<TurnMessage> messages);

    /**
     * Changes the metadata of one stored message and returns the message as it then stands, as one
     * step — what a turn's journal promises of it, said there
     * ({@link ai.mindconnect.agent.loop.port.out.TurnJournal#updateMessageMetadata}), holds here for
     * the step and for {@code change}. What a message says is never changed: a session keeps
     * everything as it was said, and whoever wants the model to read something else in its place
     * says so here — see {@link #COMPRESSED}.
     *
     * @throws IllegalArgumentException if the session has no such message
     */
    TurnMessage updateMessageMetadata(SessionId sessionId, String messageId,
                                      UnaryOperator<Map<String, Object>> change);

    /** The steering messages waiting in the session; none when nothing was ever kept for it. */
    SessionSteering getSteering(SessionId sessionId);

    /**
     * Changes the session's steering messages and returns them as they then stand, read, changed
     * and written as one step: a message is taken by exactly one round, also when two workers
     * look at once.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    SessionSteering updateSteering(SessionId sessionId, UnaryOperator<SessionSteering> change);
}
