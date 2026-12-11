package ai.mindconnect.agent.management.plugin;

import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.service.ManagedAgentResolver;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.service.SessionLifecycle;
import ai.mindconnect.agent.management.service.StoredAgentSessions;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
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
 * says, in memory where none does.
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
        registry.provide(AgentManagement.class,
                () -> new RepositoryAgentManagement(registry.get(AgentRepository.class)));
        // Made on first use: the turn service is built once every plugin is installed.
        registry.provide(SessionLifecycle.class, () -> new SessionLifecycle(
                registry.get(SessionRepository.class),
                session -> registry.get(TurnService.class).findUnfinishedTurn(session),
                session -> registry.get(TurnService.class).getSessionStatus(session),
                registry.get(SessionEventPublisher.class), registry.all(SessionCleanup.class)));
        registry.provide(SessionManagement.class, () -> new RepositorySessionManagement(
                registry.get(SessionRepository.class), registry.get(SessionStore.class),
                registry.get(AgentRepository.class),
                registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted),
                registry.get(SessionLifecycle.class), registry.get(ScopeSupplier.class)));
        // Hears every session, of whatever namespace: what a user is told is about their sessions everywhere.
        registry.contribute(SessionLifecycleListener.class,
                event -> registry.get(SessionLifecycle.class).session(event));
        registry.contribute(SessionAgentResolver.class,
                session -> new ManagedAgentResolver(registry.get(AgentManagement.class)));
        StoredAgentSessions.install(registry);
    }
}
