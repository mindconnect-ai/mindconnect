package ai.mindconnect.agent.management;

import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import ai.mindconnect.agent.management.api.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agents and sessions of an installation, kept in the repositories the
 * runtime is given: the management API over them, the runtime's session
 * store on the same sessions, the stored agents as the agents another
 * agent finds by name, and what a user is told about their sessions. The
 * agents are kept where a store plugin says, in memory where none does.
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
                session -> registry.get(TurnService.class).runningTurn(session),
                session -> registry.get(TurnService.class).openInterruptions(session),
                request -> registry.get(TurnService.class).submit(request)));
        registry.provide(SessionManagement.class, () -> new RepositorySessionManagement(
                registry.get(SessionRepository.class), registry.get(SessionStore.class),
                registry.get(AgentRepository.class),
                registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted),
                registry.all(SessionCleanup.class), registry.get(SessionLifecycle.class)));
        // Hears every session, of whatever namespace: what a user is told is about their sessions everywhere.
        registry.contribute(SessionEventListener.class,
                event -> registry.get(SessionLifecycle.class).onEvent(event));
        registry.contribute(SessionAgentResolver.class,
                session -> new ManagedAgentResolver(registry.get(AgentManagement.class)));
        // However a turn is started, a session that refers to a stored agent runs on that agent as it stands
        // now: the session's copy is brought up to date before the turn takes its agent from the session.
        registry.before(SessionHook.TURN_INPUT, input -> {
            Session session = input.session();
            registry.get(SessionManagement.class).agentOf(session.id())
                    .filter(current -> !current.equals(session.agent()))
                    .ifPresent(current -> registry.get(SessionRepository.class)
                            .update(session.id(), stored -> stored.withAgent(current)));
            return BeforeOutcome.proceed(input);
        });
    }
}
