package ai.mindconnect.agent.management.plugin;

import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.service.CheckedManagement;
import ai.mindconnect.agent.management.service.SessionLifecycle;
import ai.mindconnect.agent.management.service.StoredAgentSessions;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agents and sessions of an installation: the management API over the
 * repositories the runtime is given. The agents are kept where a store plugin
 * says, in memory where none does. The registry hands out the management
 * services only as the access guard lets the current work use them
 * ({@link CheckedManagement}).
 */
public final class ManagementPlugin implements Plugin {

    @Override
    public String name() {
        return "management";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(AgentRepository.class, () -> new InMemoryAgentRepository(registry.get(ScopeSupplier.class)));
        registry.provide(SessionStore.class, () -> new DefaultSessionStore(registry.get(SessionRepository.class),
                registry.get(SessionMessageRepository.class)));
        // Made on first use: the turn service is built once every plugin is installed.
        registry.provide(SessionLifecycle.class, () -> new SessionLifecycle(
                registry.get(SessionRepository.class),
                session -> registry.get(TurnService.class).findUnfinishedTurn(session),
                session -> registry.get(TurnService.class).getSessionStatus(session),
                registry.get(SessionEventPublisher.class), registry.all(SessionCleanup.class)));
        // Hears every session, of whatever namespace: what a user is told is about their sessions everywhere.
        registry.contribute(SessionLifecycleListener.class,
                event -> registry.get(SessionLifecycle.class).session(event));
        CheckedManagement.install(registry);
        StoredAgentSessions.install(registry);
    }
}
