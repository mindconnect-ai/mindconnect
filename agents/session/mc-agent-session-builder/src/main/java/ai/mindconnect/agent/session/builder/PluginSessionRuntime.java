package ai.mindconnect.agent.session.builder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.EventType;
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
    public Session session(SessionId sessionId) {
        return sessionService().find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()));
    }

    @Override
    public Optional<Turn> unfinishedTurn(SessionId sessionId) {
        return turnService().unfinishedTurn(sessionId);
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
        AtomicReference<TurnId> own = new AtomicReference<>();
        return stopped(starter().follow(sessionId, ofItsSession(sessionId, own, listener), () -> {
            own.set(turnService().submit(new TurnRequest(sessionId, content, Map.of())));
            return Optional.of(own.get());
        }).orElseThrow());
    }

    @Override
    public Turn resume(TurnId turnId, List<InterruptionAnswer> answers, SessionEventListener listener) {
        Turn turn = turn(turnId);
        return stopped(starter().submitAnswer(turnId, answers,
                ofItsSession(turn.sessionId(), new AtomicReference<>(turnId), listener)));
    }

    @Override
    public Turn attach(TurnId turnId, SessionEventListener listener) {
        Turn turn = turn(turnId);
        return stopped(starter().follow(turnId, ofItsSession(turn.sessionId(), new AtomicReference<>(turnId), listener)));
    }

    private Turn turn(TurnId turnId) {
        return turnService().find(turnId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId.value()));
    }

    /**
     * What a blocking call's listener hears of the session tree a follow hears: the session's own
     * events, and that a sub-agent the turn called began or is done — not what the sub-agents say
     * in their own sessions. The follow hands on nothing before the turn is named, so {@code own} is set.
     */
    private static SessionEventListener ofItsSession(SessionId sessionId, AtomicReference<TurnId> own,
                                                     SessionEventListener listener) {
        return event -> {
            boolean calledByIt = (event.is(EventType.SUB_AGENT_STARTED) || event.is(EventType.SUB_AGENT_DONE))
                    && event.parentTurnId().filter(own.get()::equals).isPresent();
            if (event.sessionId().equals(sessionId) && !event.ofSubAgent() || calledByIt) {
                listener.onEvent(event);
            }
        };
    }

    /** Waits for the follow's standstill. */
    private static Turn stopped(CompletableFuture<Turn> following) {
        try {
            return following.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the turn failed", e.getCause());
        }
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
