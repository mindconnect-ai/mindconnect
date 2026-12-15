package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a plugin registry, started by {@link #start}: the session and turn services are
 * what the registry's plugins provide, the handles it hands out are {@link RuntimeSessionHandle}s, and
 * closing closes the session handles that listen, stops the workers and closes the registry. A handle
 * is held from its first listener on ({@link RuntimeSessionHandle.Owner}); one that never listened
 * holds nothing, and is closed with the runtime all the same, as it asks the runtime on each use.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    private final Set<SessionHandle> handles = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Holds the handles that listen, so closing the runtime lets go of their listeners. */
    private final RuntimeSessionHandle.Owner owner = new RuntimeSessionHandle.Owner() {

        @Override
        public void hold(SessionHandle handle) {
            handles.add(handle);
            if (closed.get()) {
                handle.close();     // closed meanwhile: close() may have missed it
                requireOpen();
            }
        }

        @Override
        public void letGo(SessionHandle handle) {
            handles.remove(handle);
        }

        @Override
        public boolean isClosed() {
            return closed.get();
        }
    };

    /**
     * @param registry    the registry the runtime's plugins were installed in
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
        return handOut(sessionService().createSession(sessionSpec).id());
    }

    @Override
    public Optional<SessionHandle> openExistingSession(SessionId sessionId) {
        requireOpen();
        return sessionService().findSession(sessionId).map(session -> handOut(session.id()));
    }

    /**
     * A handle on the session, held from its first listener until it or the runtime is closed.
     *
     * @throws IllegalStateException once the runtime is closed
     */
    private SessionHandle handOut(SessionId sessionId) {
        requireOpen();
        return new RuntimeSessionHandle(sessionService(), turnService(), sessionId, this::openSession, owner);
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The session runtime is closed");
        }
    }

    /** Whether the runtime holds the handle to close it: it listens, and was closed by neither itself nor the runtime. */
    boolean holds(SessionHandle handle) {
        return handles.contains(handle);
    }

    @Override
    public void start() {
        try {
            registry.start();
        } catch (RuntimeException e) {
            close();        // what was opened before the start failed, with the locks it holds
            throw e;
        }
    }

    @Override
    public void close() {
        if (closed.getAndSet(true)) {
            return;
        }
        List.copyOf(handles).forEach(SessionHandle::close);
        stopWorkers.run();
        registry.close();
    }

    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }
}
