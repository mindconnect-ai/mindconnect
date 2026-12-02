package ai.mindconnect.agent.session.builder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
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
    /** The follows of the blocking calls and futures handed out, which closing the runtime fails. */
    private final Set<TurnFollow> following = ConcurrentHashMap.newKeySet();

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

    @Override
    public CompletableFuture<Turn> submit(SessionId sessionId, List<ContentPart> content, SessionEventListener listener) {
        return followed(turnService().submit(new TurnRequest(sessionId, content, Map.of())), listener).standstill();
    }

    @Override
    public Turn start(SessionId sessionId, List<ContentPart> content, SessionEventListener listener) {
        return stoodStill(followed(turnService().submit(new TurnRequest(sessionId, content, Map.of())), listener));
    }

    @Override
    public Turn resume(TurnId turnId, List<InterruptionAnswer> answers, SessionEventListener listener) {
        if (!answers.isEmpty()) {
            turnService().resume(turnId, answers);
        }
        return stoodStill(followed(turnId, listener));
    }

    @Override
    public CompletableFuture<Turn> follow(TurnId turnId, SessionEventListener listener) {
        return followed(turnId, listener).standstill();
    }

    /** Follows the turn to its standstill, where the listener is let go; closing the runtime fails the wait. */
    private TurnFollow followed(TurnId turnId, SessionEventListener listener) {
        TurnFollow follow = turnService().follow(turnId, listener);
        following.add(follow);
        follow.standstill().whenComplete((turn, failure) -> {
            following.remove(follow);
            follow.close();
        });
        return follow;
    }

    private static Turn stoodStill(TurnFollow follow) {
        try {
            return follow.standstill().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the turn failed", e.getCause());
        }
    }

    @Override
    public void close() {
        List.copyOf(following).forEach(TurnFollow::close);
        stopWorkers.run();
        registry.close();
    }
}
