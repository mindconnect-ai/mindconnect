package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, the handles it hands out are {@link RuntimeSessionHandle}s, and
 * closing closes the open session handles, stops the workers and closes the registry.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    private final Set<SessionHandle> handles = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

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
    public SessionHandle openSession(SessionSpec sessionSpec) {
        requireOpen();
        return handOut(sessionService().createSession(sessionSpec));
    }

    @Override
    public Optional<SessionHandle> openExistingSession(SessionId sessionId) {
        requireOpen();
        return sessionService().findSession(sessionId).map(this::handOut);
    }

    /**
     * A handle on {@code session}, held until it or the runtime is closed.
     *
     * @throws IllegalStateException once the runtime is closed, or is being closed
     */
    private SessionHandle handOut(Session session) {
        requireOpen();
        SessionHandle handle = new RuntimeSessionHandle(sessionService(), turnService(), session, this::openSession,
                handles::remove);
        handles.add(handle);
        if (closed.get()) {
            handle.close();     // closed meanwhile: close() may have missed it
            requireOpen();
        }
        return handle;
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The session runtime is closed");
        }
    }

    /** Whether the handle is still held: open, and closed by neither itself nor the runtime. */
    boolean holds(SessionHandle handle) {
        return handles.contains(handle);
    }

    @Override
    public void close() {
        closed.set(true);
        List.copyOf(handles).forEach(SessionHandle::close);
        stopWorkers.run();
        registry.close();
    }

    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }
}
