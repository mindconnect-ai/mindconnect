package ai.mindconnect.agent.runtime.store;

import java.time.Clock;

import ai.mindconnect.agent.runtime.store.SessionMessageRepository;
import ai.mindconnect.agent.runtime.store.SessionRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Sessions and their messages kept in memory, gone with the process. */
public final class InMemorySessionRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "session-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SessionRepository.class, () -> new InMemorySessionRepository(registry.get(ScopeSupplier.class)));
        registry.provide(SessionMessageRepository.class,
                () -> new InMemorySessionMessageRepository(registry.get(ScopeSupplier.class), Clock.systemUTC()));
    }
}
