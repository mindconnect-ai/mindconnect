package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, and closing stops the workers and closes the registry.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    /**
     * What listens with no handle of its own, which closing the runtime lets go: the follows of the
     * turns that are waited for or heard, and the listeners sessions were opened with.
     */
    private final Set<Subscription> listening = ConcurrentHashMap.newKeySet();

    /**
     * @param registry    the started registry the runtime's plugins were installed in
     * @param stopWorkers stops the workers that run the turns, where they are this runtime's own,
     *                    and closes what the builder made for the runtime
     */
    PluginSessionRuntime(PluginRegistry registry, Runnable stopWorkers) {
        this.registry = registry;
        this.stopWorkers = stopWorkers;
    }

    private SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    @Override
    public Session open(SessionSpec spec) {
        return sessionService().open(spec);
    }

    @Override
    public Session open(SessionSpec spec, SessionListener listener) {
        Session session = sessionService().open(spec);
        // Nobody knows the session yet: nothing happens in it before the listener is in place.
        listening.add(listen(session.id(), listener));
        return session;
    }

    @Override
    public Subscription listen(SessionId session, SessionListener listener) {
        return sessionService().listen(session, listener);
    }

    @Override
    public Session getSession(SessionId id) {
        return sessionService().find(id).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + id.value()));
    }

    @Override
    public Turn run(TurnRequest request) {
        return stoodStill(turnService().submit(request));
    }

    @Override
    public TurnId submit(TurnRequest request, TurnListener listener) {
        TurnId turnId = turnService().submit(request);
        TurnFollow follow = turnService().follow(turnId, listener);
        Subscription held = follow::close;
        listening.add(held);
        follow.end().whenComplete((ended, letGo) -> listening.remove(held));
        return turnId;
    }

    @Override
    public Turn getTurn(TurnId id) {
        return turnService().find(id).orElseThrow(() -> new IllegalArgumentException("There is no turn " + id.value()));
    }

    @Override
    public Turn resume(TurnId id, InterruptionAnswer... answers) {
        submitResume(id, answers);
        return stoodStill(id);
    }

    @Override
    public void submitResume(TurnId id, InterruptionAnswer... answers) {
        if (answers.length > 0) {
            turnService().resume(id, List.of(answers));
        }
    }

    @Override
    public Steering steer(TurnId id, List<ContentPart> content) {
        return turnService().steer(id, content);
    }

    @Override
    public void cancel(TurnId id) {
        turnService().cancel(id);
    }

    @Override
    public List<TurnMessage> getMessages(SessionId session) {
        return registry.get(SessionStore.class).messages(session);
    }

    /** Follows the turn to its next standstill, nobody listening; closing the runtime fails the wait. */
    private Turn stoodStill(TurnId turnId) {
        TurnFollow follow = turnService().follow(turnId, event -> { });
        Subscription held = follow::close;
        listening.add(held);
        try {
            return follow.standstill().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the turn", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the turn failed", e.getCause());
        } finally {
            listening.remove(held);
            follow.close();
        }
    }

    @Override
    public void close() {
        List.copyOf(listening).forEach(Subscription::close);
        stopWorkers.run();
        registry.close();
    }
}
