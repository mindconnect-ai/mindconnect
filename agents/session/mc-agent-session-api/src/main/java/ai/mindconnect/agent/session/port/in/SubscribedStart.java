package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;

/**
 * Opens a session, or sets a turn going, with a listener that is subscribed before anything can
 * happen: it hears the session and every session beneath it — the sub-agents' too — so nothing is
 * missed between subscribing and starting. The calls return at once.
 *
 * <p>A turn's future completes at the turn's first standstill: it has ended — completed, failed or
 * cancelled, which the {@link Turn}'s status and outcome say — or the turn itself waits for an
 * answer ({@link Turn#waitsForAnswer()}). A sub-agent in the background that asks does not count:
 * the turn above it runs on. Every event up to the standstill has been handed to the listener
 * before the future completes. The listener goes on hearing the session after a standstill where
 * the turn waits, through its {@code resume}, until the turn is over; then it is let go.
 */
public interface SubscribedStart {

    /**
     * Opens the session {@code spec} describes and subscribes {@code listener} to it and every
     * session beneath it, as {@link SessionService#subscribeIncludingChildSessions} does. Nothing
     * happens in a new session before a turn is set going in it, so the listener misses nothing.
     */
    SubscribedSession openSession(SessionSpec spec, SessionEventListener listener);

    /**
     * Says {@code content} in the session as a new turn — the session's next, as
     * {@link TurnService#submit} — with {@code listener} subscribed first.
     *
     * @return completes at the turn's first standstill, see {@link SubscribedStart}
     * @throws ai.mindconnect.agent.session.domain.TurnRefusedException if a guard refuses the
     *         message; no turn exists then, and the listener is let go
     */
    CompletableFuture<Turn> submit(SessionId sessionId, List<ContentPart> content, SessionEventListener listener);

    /** As {@link #submit(SessionId, List, SessionEventListener)}, for a message that is text only. */
    default CompletableFuture<Turn> submit(SessionId sessionId, String message, SessionEventListener listener) {
        return submit(sessionId, List.of(new ContentPart.Text(message)), listener);
    }

    /**
     * Answers what the turn asked, as {@link TurnService#resume}, with {@code listener} subscribed
     * first: for a caller that answers where nobody listens any more — a new request, a process
     * started again. With no answers nothing is set going, and a turn that already stands still
     * completes the future at once.
     *
     * @return completes at the turn's next standstill
     * @throws IllegalArgumentException if there is no such turn
     */
    CompletableFuture<Turn> submitAnswer(TurnId turnId, List<InterruptionAnswer> answers, SessionEventListener listener);
}
