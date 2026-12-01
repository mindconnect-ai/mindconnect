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
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.domain.TurnId;

/**
 * Prints the answers of the session's own turns to stdout while they are written, in text mode,
 * each turn's on a line of its own; in JSON mode the answers come at the end. The turns of
 * sub-agents are not printed: what the session's agent makes of them is.
 */
final class TextStream implements SessionEventListener {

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
    public void onEvent(SessionEvent event) {
        if (!event.sessionId().equals(sessionId) || event.ofSubAgent() || event.turnId().isEmpty()) {
            return;
        }
        TurnId turnId = event.turnId().get();
        if (printing) {
            event.as(EventType.TEXT_DELTA).ifPresent(delta -> print(turnId, delta.text()));
        }
        if (event.is(EventType.DONE) || event.is(EventType.FAILED) || event.is(EventType.CANCELLED)) {
            endOf(turnId).complete(null);
        }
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
