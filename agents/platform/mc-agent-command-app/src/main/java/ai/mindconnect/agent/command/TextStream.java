package ai.mindconnect.agent.command;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;

/**
 * Prints the answers of the session's own turns to stdout while they are written, in text mode,
 * each turn's on a line of its own; in JSON mode the answers come at the end. It hears the whole
 * session tree and passes by the turns of sub-agents: what the session's agent makes of them is
 * printed.
 */
final class TextStream implements SessionListener {

    /**
     * How long the end of a turn that has ended may take to be told here. The events reach the
     * listener on a thread of its own, a little after the turn has ended; the limit only keeps an
     * end that is never told from holding the call.
     */
    private static final Duration END_TOLD_WITHIN = Duration.ofSeconds(10);

    private final SessionId sessionId;
    private final PrintStream out;
    private final boolean printing;
    private final Set<TurnId> streamed = ConcurrentHashMap.newKeySet();
    private final Map<TurnId, CompletableFuture<Void>> ends = new ConcurrentHashMap<>();
    private TurnId lastPrinted;

    TextStream(SessionId sessionId, PrintStream out, boolean printing) {
        this.sessionId = sessionId;
        this.out = out;
        this.printing = printing;
    }

    @Override
    public void onEvent(TurnEvent event) {
        // Only the answer as it is written is printed; the whole steps are in the result.
    }

    @Override
    public void onDelta(TurnDelta delta) {
        if (printing && delta.kind() == TurnDelta.Kind.TEXT && delta.sessionId().equals(sessionId)
                && !delta.ofSubAgent()) {
            print(delta.turnId(), delta.text());
        }
    }

    @Override
    public void onEnded(Turn turn) {
        if (turn.sessionId().equals(sessionId) && turn.parentId().isEmpty()) {
            endOf(turn.id()).complete(null);
        }
    }

    @Override
    public void onEvent(SessionLifecycleEvent event) {
        // What changes about the session as a whole is not printed.
    }

    /** Whether any of the turn's answer was printed: a model that does not stream has printed nothing. */
    boolean streamed(TurnId turnId) {
        return streamed.contains(turnId);
    }

    boolean streamedAny() {
        return !streamed.isEmpty();
    }

    /** Waits until the end of a turn that has ended is told here, so all its answer is printed before what follows. */
    void awaitEnd(TurnId turnId) {
        if (!printing) {
            return;
        }
        try {
            endOf(turnId).get(END_TOLD_WITHIN.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            // Its answer is in the result either way; only what was not printed by then is missing on stdout.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the end of turn " + turnId.value(), e);
        }
    }

    private void print(TurnId turnId, String text) {
        if (lastPrinted != null && !lastPrinted.equals(turnId)) {
            out.println();
        }
        out.print(text);
        out.flush();
        streamed.add(turnId);
        lastPrinted = turnId;
    }

    private CompletableFuture<Void> endOf(TurnId turnId) {
        return ends.computeIfAbsent(turnId, any -> new CompletableFuture<>());
    }
}
