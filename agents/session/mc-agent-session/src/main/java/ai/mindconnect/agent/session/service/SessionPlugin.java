package ai.mindconnect.agent.session.service;

import java.time.Clock;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What the session level has when nobody chose: one fixed namespace with nobody acting, and
 * sessions kept as long as the process. Each is a default — a plugin that provides a scope of its
 * own, or keeps sessions on files or in Postgres, takes its place whatever the order they are
 * installed in. The store is the one over whichever repositories there are.
 */
public final class SessionPlugin implements Plugin {

    @Override
    public String name() {
        return "session";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(ScopeSupplier.class, () -> ScopeSupplier.fixed(Scope.local()));
        registry.provideDefault(SessionRepository.class,
                () -> new InMemorySessionRepository(registry.get(ScopeSupplier.class)));
        registry.provideDefault(SessionMessageRepository.class,
                () -> new InMemorySessionMessageRepository(registry.get(ScopeSupplier.class), Clock.systemUTC()));
        registry.provideDefault(SessionStore.class, () -> new DefaultSessionStore(
                registry.get(SessionRepository.class), registry.get(SessionMessageRepository.class)));
    }
}
