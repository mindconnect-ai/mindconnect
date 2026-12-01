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
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.SubscribedSession;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, and closing stops the workers and closes the registry.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    /** Made on first use: the services it follows are not asked for while the runtime is built. */
    private SubscribedStarter starter;

    /**
     * @param registry    the started registry the runtime's plugins were installed in
     * @param stopWorkers stops the workers that run the turns, where they are this runtime's own,
     *                    and closes what the builder made for the runtime
     */
    PluginSessionRuntime(PluginRegistry registry, Runnable stopWorkers) {
        this.registry = registry;
        this.stopWorkers = stopWorkers;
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
        return registry.get(SessionEventHub.class).subscribe(user, listener);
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

    private synchronized SubscribedStarter starter() {
        if (starter == null) {
            starter = new SubscribedStarter(sessionService(), turnService());
        }
        return starter;
    }

    @Override
    public SubscribedSession openSession(SessionSpec spec, SessionEventListener listener) {
        return starter().openSession(spec, listener);
    }

    @Override
    public CompletableFuture<Turn> submit(SessionId sessionId, List<ContentPart> content, SessionEventListener listener) {
        return starter().submit(sessionId, content, listener);
    }

    @Override
    public CompletableFuture<Turn> submitAnswer(TurnId turnId, List<InterruptionAnswer> answers,
                                                SessionEventListener listener) {
        return starter().submitAnswer(turnId, answers, listener);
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
     * Follows the session's stream while {@code starting} sets the turn going and returns it once it
     * stands still; a stop on the stream wakes the wait, decided on the stream's thread so every
     * event is handed on first. A turn that nothing sets going — a resume with no answer — may stand
     * still already, and no stop will come: it is looked at once. A turn the queue forgot under its
     * retention before its stop was heard here is taken as the turn service's wait saw it stop.
     */
    private Turn untilItStops(SessionId sessionId, SessionEventListener listener, boolean setsGoing,
                              Supplier<TurnId> starting) {
        CompletableFuture<Turn> stopped = new CompletableFuture<>();
        AtomicReference<TurnId> started = new AtomicReference<>();
        AtomicReference<CompletableFuture<Turn>> seenStopping = new AtomicReference<>();
        Object beingStarted = new Object();
        try (Subscription following = sessionService().subscribeIncludingChildSessions(sessionId, event -> {
            if (event.sessionId().equals(sessionId) && !event.ofSubAgent()
                    || calledByIt(event, started, beingStarted)) {
                listener.onEvent(event);
            }
            boolean stops = event.endsTurn() || event.is(EventType.WAITING);
            if (stops) {
                // Waits while the turn is set going: a stop heard before its id is known is not lost.
                synchronized (beingStarted) {
                    // A turn below that ends is no stop of this one; one that asks leaves it waiting too.
                    if (event.is(EventType.WAITING) || event.turnId().filter(started.get()::equals).isPresent()) {
                        Optional<Turn> turn = turnService().find(started.get());
                        if (turn.isPresent()) {
                            turn.filter(Turn::standsStill).ifPresent(stopped::complete);
                        } else {
                            seenStopping.get().whenComplete((seen, failure) -> {
                                if (failure == null) {
                                    stopped.complete(seen);
                                } else {
                                    stopped.completeExceptionally(failure);
                                }
                            });
                        }
                    }
                }
            }
        })) {
            synchronized (beingStarted) {
                started.set(starting.get());
                seenStopping.set(seenStopping(started.get()));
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
        } finally {
            Optional.ofNullable(seenStopping.get()).ifPresent(wait -> wait.cancel(false));
        }
    }

    /** The turn service's wait for the turn, which outlasts the queue forgetting it; failed for a turn gone already. */
    private CompletableFuture<Turn> seenStopping(TurnId turnId) {
        try {
            return turnService().whenStopped(turnId);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "The turn " + turnId.value() + " was forgotten under the task queue's retention before it was read", e));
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
        return Optional.ofNullable(turnId).flatMap(turnService()::find).filter(Turn::standsStill);
    }

    @Override
    public void close() {
        synchronized (this) {
            if (starter != null) {
                starter.close();
            }
        }
        stopWorkers.run();
        registry.close();
    }
}
