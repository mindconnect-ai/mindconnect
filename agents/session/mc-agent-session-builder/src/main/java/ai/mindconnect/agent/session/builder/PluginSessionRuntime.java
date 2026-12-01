package ai.mindconnect.agent.session.builder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, and closing stops the workers and closes the registry.
 * The waiting of {@link #start}, {@link #resume} and {@link #attach} lives here and not in the port, because it
 * follows the session's stream of this runtime and the stops its turn service tells.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    private final UserEventHub userEventHub;

    /**
     * @param registry    the started registry the runtime's plugins were installed in
     * @param stopWorkers stops the workers that run the turns, where they are this runtime's own,
     *                    and closes what the builder made for the runtime
     * @param userEventHub  the listener contributed to the registry that hands each user their sessions' events
     */
    PluginSessionRuntime(PluginRegistry registry, Runnable stopWorkers, UserEventHub userEventHub) {
        this.registry = registry;
        this.stopWorkers = stopWorkers;
        this.userEventHub = userEventHub;
    }

    @Override
    public SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    @Override
    public TurnService turnService() {
        return registry.get(TurnService.class);
    }

    @Override
    public Subscription subscribe(UserId user, SessionEventListener listener) {
        return userEventHub.subscribe(user, listener);
    }

    @Override
    public List<TurnMessage> messages(SessionId sessionId) {
        return registry.get(SessionStore.class).messages(sessionId);
    }

    @Override
    public SessionUsage usage(SessionId sessionId) {
        Map<String, Boolean> ofThisSession = new HashMap<>();
        return SessionUsage.of(registry.get(SessionStore.class).history(sessionId).stream()
                .filter(stored -> stored.message().turnId() == null || ofThisSession.computeIfAbsent(
                        stored.message().turnId(), turnId -> isTurnOf(sessionId, turnId)))
                .toList());
    }

    @Override
    public SessionUsage usageIncludingChildSessions(SessionId sessionId) {
        SessionUsage counted = usage(sessionId);
        for (Session child : registry.get(SessionRepository.class).findByParent(sessionId)) {
            counted = counted.plus(usageIncludingChildSessions(child.id()));
        }
        return counted;
    }

    /**
     * Whether the turn ran in this session and not in the one it was forked from. A turn the turn
     * service does not know counts as the session's: what a fork was given stays counted once its
     * source is gone.
     */
    private boolean isTurnOf(SessionId sessionId, String turnId) {
        return turnService().find(TurnId.of(turnId)).map(turn -> turn.sessionId().equals(sessionId)).orElse(true);
    }

    @Override
    public Turn start(SessionId sessionId, List<ContentPart> content, SessionEventListener listener) {
        return untilItStops(sessionId, listener, true,
                () -> turnService().submit(new TurnRequest(sessionId, content, Map.of())));
    }

    @Override
    public Turn resume(TurnId turnId, List<InterruptionAnswer> answers, SessionEventListener listener) {
        return untilItStops(sessionOf(turnId), listener, !answers.isEmpty(), () -> {
            turnService().resume(turnId, answers);
            return turnId;
        });
    }

    @Override
    public Turn attach(TurnId turnId, SessionEventListener listener) {
        // Nothing is set going: a turn that already stands still is looked at once, any other waited for.
        return untilItStops(sessionOf(turnId), listener, false, () -> turnId);
    }

    /** The session the turn runs in, whose stream the wait follows. */
    private SessionId sessionOf(TurnId turnId) {
        return turnService().find(turnId).map(Turn::sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId.value()));
    }

    /**
     * Follows the session's stream while {@code starting} sets the turn going, and returns the
     * turn once it stands still: over, or waiting for an answer. The listener hears every event of
     * the turn's session that is no sub-agent's, and of the sessions below the start and end of the
     * sub-agents this turn calls. The turn service tells a stop only
     * after it has recorded it, so a stop on the stream is what wakes the wait, and the turn
     * asked then is the stopped one. The sessions below count only where a sub-agent asks, which
     * leaves this turn waiting too; that one ends is no stop of this turn, and asked late it may
     * find this turn already ended with its own events still on their way. Decided on the stream's own thread, so every event before the stop
     * has been handed on when the wait returns. A turn that nothing sets going — a resume with no
     * answer — may stand still already, and no stop will come: it is looked at once.
     */
    private Turn untilItStops(SessionId sessionId, SessionEventListener listener, boolean setsGoing,
                              Supplier<TurnId> starting) {
        CompletableFuture<Turn> stopped = new CompletableFuture<>();
        AtomicReference<TurnId> started = new AtomicReference<>();
        Object beingStarted = new Object();
        try (Subscription following = sessionService().subscribeIncludingChildSessions(sessionId, event -> {
            if (event.sessionId().equals(sessionId) && !event.ofSubAgent()
                    || calledByIt(event, started, beingStarted)) {
                listener.onEvent(event);
            }
            boolean stops = event.is(EventType.DONE) || event.is(EventType.FAILED) || event.is(EventType.CANCELLED) || event.is(EventType.WAITING);
            if (stops) {
                // Waits while the turn is set going: a stop heard before its id is known is not lost.
                synchronized (beingStarted) {
                    // A turn below that ends is no stop of this one; one that asks leaves it waiting too.
                    if (event.is(EventType.WAITING) || event.turnId().filter(started.get()::equals).isPresent()) {
                        standingStill(started.get()).ifPresent(stopped::complete);
                    }
                }
            }
        })) {
            synchronized (beingStarted) {
                started.set(starting.get());
                if (!setsGoing) {
                    standingStill(started.get()).ifPresent(stopped::complete);
                }
            }
            return stopped.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the turn failed", e.getCause());
        }
    }

    /**
     * Whether the event tells that a sub-agent this turn called began or is done. Waits while the
     * turn is set going, as a stop does: the sub-agent's turn names its caller by the id not yet known.
     */
    private static boolean calledByIt(SessionEvent event, AtomicReference<TurnId> started, Object beingStarted) {
        if (!event.is(EventType.SUB_AGENT_STARTED) && !event.is(EventType.SUB_AGENT_DONE)) {
            return false;
        }
        synchronized (beingStarted) {
            return event.parentTurnId().filter(started.get()::equals).isPresent();
        }
    }

    /** The turn when it is over or waits for an answer; empty while it still goes on. */
    private Optional<Turn> standingStill(TurnId turnId) {
        return Optional.ofNullable(turnId).flatMap(turnService()::find).filter(turn -> turn.status().isFinal() || turn.waitsForAnswer());
    }

    @Override
    public void close() {
        stopWorkers.run();
        registry.close();
    }
}
