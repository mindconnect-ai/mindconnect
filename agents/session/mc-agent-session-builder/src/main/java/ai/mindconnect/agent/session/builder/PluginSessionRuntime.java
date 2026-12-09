package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, and closing closes the open session handles, stops the workers
 * and closes the registry.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    private final Set<SessionHandle> handles = ConcurrentHashMap.newKeySet();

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
        SessionHandle handle = new SessionHandle(sessionService(), turnService(), sessionService().open(sessionSpec),
                handles::remove);
        handles.add(handle);
        return handle;
    }

    @Override
    public void close() {
        List.copyOf(handles).forEach(SessionHandle::close);
        stopWorkers.run();
        registry.close();
    }

    @Override
    public <T> T get(Class<T> type) {
        return registry.get(type);
    }
}
