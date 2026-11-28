package ai.mindconnect.agent.sdk;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.SessionEvent;
import ai.mindconnect.agent.runtime.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.runtime.api.domain.Turn;
import ai.mindconnect.agent.runtime.api.domain.TurnStatus;
import ai.mindconnect.agent.runtime.api.domain.TurnId;
import ai.mindconnect.agent.runtime.api.domain.TurnRequest;
import ai.mindconnect.agent.runtime.api.port.in.SessionService;
import ai.mindconnect.agent.runtime.api.port.in.Subscription;
import ai.mindconnect.agent.runtime.api.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * An agent runtime running in this process. The runtime is its own
 * container: what its plugins provide is asked for here, by type — the
 * runtime API to open a session, submit a turn and follow it, and whatever
 * else was put together with it. This class adds nothing to that — it holds
 * what was put together and closes it.
 */
public final class AgentRuntime implements AutoCloseable {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;

    /**
     * @param registry    the started registry the runtime's plugins were installed in
     * @param stopWorkers stops the workers that run the turns, where they are this runtime's own
     */
    public AgentRuntime(PluginRegistry registry, Runnable stopWorkers) {
        this.registry = registry;
        this.stopWorkers = stopWorkers;
    }

    public static AgentRuntimeBuilder builder() {
        return new AgentRuntimeBuilder();
    }

    public SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    public TurnService turnService() {
        return registry.get(TurnService.class);
    }

    /**
     * Says {@code message} in the session and waits until the turn has ended
     * or stopped to ask — the session's counterpart of a loop's {@code start}.
     * What the turn reports on the way goes to {@code events}; a turn that
     * {@linkplain Turn#waitsForAnswer() waits for an answer} lists what it asks in its interruptions,
     * for {@link #resume}.
     */
    public Turn start(Session session, String message, TurnEventListener events) {
        return untilItStops(session.id(), events,
                () -> turnService().submit(TurnRequest.text(session.id(), message)));
    }

    /** Answers what the turn asked and waits again until it has ended or stops to ask once more. */
    public Turn resume(Turn turn, TurnEventListener events, List<InterruptionAnswer> answer) {
        return untilItStops(turn.sessionId(), events, () -> {
            turnService().resume(turn.id(), answer);
            return turn.id();
        });
    }

    /** As {@link #start(Session, String, TurnEventListener)}, for a program that reads the answer when the turn is over. */
    public Turn start(Session session, String message) {
        return start(session, message, event -> { });
    }

    /** As {@link #resume(Turn, TurnEventListener, List)}, nobody watching. */
    public Turn resume(Turn turn, InterruptionAnswer... answer) {
        return resume(turn, event -> { }, List.of(answer));
    }

    /**
     * Says {@code message} in the session and returns the answer; a further message in the same
     * session continues the conversation. A turn that ends without an answer — it stops to ask,
     * reaches the round cap or is cancelled — is not passed off as an empty answer: it is thrown
     * as the {@link TurnNotCompletedException} the loop's own {@code ask} throws, whose outcome
     * says which and lists what the turn asks; a turn that failed is thrown as an
     * {@link IllegalStateException} with its error. A program whose turns may ask uses
     * {@link #start(Session, String)} and {@link #resume(Turn, InterruptionAnswer...)}.
     */
    public String ask(Session session, String message) {
        Turn turn = start(session, message);
        if (turn.status() == TurnStatus.FAILED) {
            throw new IllegalStateException("The turn failed: " + turn.error());
        }
        if (turn.status() != TurnStatus.COMPLETED) {
            throw new TurnNotCompletedException(outcomeOf(turn));
        }
        return turn.outcome().text();
    }

    /** A waiting turn's outcome names what it asks, also where the runtime has recorded none yet. */
    private static TurnOutcome outcomeOf(Turn turn) {
        if (!turn.waitsForAnswer()) {
            return turn.outcome();
        }
        TurnOutcome recorded = turn.outcome();
        return TurnOutcome.waiting(
                turn.interruption().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruption(),
                recorded == null ? Usage.ZERO : recorded.usage(),
                recorded == null ? 0 : recorded.rounds());
    }

    /**
     * Follows the session's stream while {@code starting} sets the turn going,
     * and returns the turn once its state says it stands still. The stream
     * wakes the wait at once; the state is what decides, since an event may
     * arrive a moment before the state is written — and a turn that fails
     * before it can say so must not leave the caller waiting.
     */
    private Turn untilItStops(SessionId sessionId, TurnEventListener events, Supplier<TurnId> starting) {
        LinkedBlockingQueue<SessionEvent> stopped = new LinkedBlockingQueue<>();
        try (Subscription following = sessionService().stream(sessionId, false, event -> {
            boolean own = event.sessionId().equals(sessionId) && !event.ofSubAgent();
            switch (event.known()) {
                case TurnStreamEvent reported when own -> events.onEvent(reported);
                case SessionStreamEvent.Waiting waiting when own -> stopped.add(event);
                case SessionStreamEvent.Done done when own -> stopped.add(event);
                case SessionStreamEvent.Error error when own -> stopped.add(event);
                default -> { }
            }
        })) {
            TurnId turnId = starting.get();
            Turn turn = turnService().find(turnId).orElseThrow();
            while (!turn.status().isFinal() && !turn.waitsForAnswer()) {
                stopped.poll(100, TimeUnit.MILLISECONDS);
                turn = turnService().find(turnId).orElseThrow();
            }
            return turn;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        }
    }

    /** What a plugin provides under this type; a runtime that was put together without it fails here. */
    public <T> T service(Class<T> type) {
        return registry.get(type);
    }

    /** Like {@link #service}, for a part a runtime may have been put together without. */
    public <T> Optional<T> find(Class<T> type) {
        return registry.find(type);
    }

    /** Everything the plugins contributed under this type, in the order contributed. */
    public <T> List<T> all(Class<T> type) {
        return registry.all(type);
    }

    /** Stops the workers; turns that are running are not waited for. */
    @Override
    public void close() {
        stopWorkers.run();
        registry.close();
    }
}
