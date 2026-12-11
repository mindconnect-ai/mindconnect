package ai.mindconnect.agent.management.service;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The management services as the registry hands them out: only as the {@link AccessGuard} lets the current
 * work use them ({@link AccessCheckedAgentManagement}, {@link AccessCheckedSessionManagement}), one door for
 * the management API, REST and the UIs alike. The services underneath are never handed out; work that must
 * see and change everything runs as the system, in a scope without a user. A session's agent calls the
 * sub-agents its user may use ({@link ManagedAgentResolver}).
 */
public final class CheckedManagement {

    private CheckedManagement() {
    }

    public static void install(PluginRegistry registry) {
        Supplier<Optional<AccessGuard>> guard = () -> registry.find(AccessGuard.class);
        // The agents themselves, unchecked: for the checks themselves alone.
        Supplier<AgentManagement> agents = () -> new RepositoryAgentManagement(registry.get(AgentRepository.class));
        registry.provide(AgentManagement.class, () -> new AccessCheckedAgentManagement(agents.get(), guard,
                () -> registry.find(AccessGrantFollower.class)));
        registry.provide(SessionManagement.class, () -> new AccessCheckedSessionManagement(new RepositorySessionManagement(
                registry.get(SessionRepository.class), registry.get(SessionStore.class),
                registry.get(AgentRepository.class),
                registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted),
                registry.get(SessionLifecycle.class), registry.get(ScopeSupplier.class)),
                agents.get(), guard, registry.get(ScopeSupplier.class)));
        // Whoever the turn runs for, the session's user is asked.
        registry.contribute(SessionAgentResolver.class,
                session -> new ManagedAgentResolver(agents.get(), session.userId(), guard));
    }
}
