package ai.mindconnect.agent.api.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.service.SessionLifecycle;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A runtime that knows sessions and nothing else: what a test of session access needs. */
public final class SessionFixture {

    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    private final DefaultSessionStore store;
    private final SessionManagement management;
    private final PluginRegistry runtime;

    public SessionFixture() {
        var sessions = new InMemorySessionRepository(ScopeSupplier.fixed(new Namespace("test")));
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.fixed(new Namespace("test")), java.time.Clock.systemUTC());
        store = new DefaultSessionStore(sessions, messages);
        // A spy, so a test can look at what reached the management.
        // Without a runtime's hub: what the lifecycle says about a session, it hears itself.
        AtomicReference<SessionLifecycle> heard = new AtomicReference<>();
        SessionLifecycle lifecycle = new SessionLifecycle(sessions, session -> Optional.empty(),
                session -> SessionStatus.IDLE,
                new SessionEventPublisher() {
                    @Override
                    public void publish(TurnEvent event) {
                        throw new UnsupportedOperationException("no turns here");
                    }

                    @Override
                    public void publish(SessionLifecycleEvent event) {
                        heard.get().session(event);
                    }
                }, List.of());
        heard.set(lifecycle);
        management = org.mockito.Mockito.spy(new RepositorySessionManagement(sessions, store,
                new InMemoryAgentRepository(ScopeSupplier.fixed(new Namespace("test"))), SessionDirectoryPolicy.unrestricted(),
                lifecycle, ScopeSupplier.local()));
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> management);
        // Enough of the runtime's own session service to find a session by its id.
        SessionService found = org.mockito.Mockito.mock(SessionService.class);
        org.mockito.Mockito.when(found.findSession(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> store.findById(call.getArgument(0)));
        registry.provide(SessionService.class, () -> found);
        // The installation's rules, as the runtime has them: without namespaces, nobody oversees anybody.
        registry.install(new ai.mindconnect.namespace.access.plugin.AccessPlugin());
        registry.start();
        runtime = registry;
    }

    public PluginRegistry runtime() {
        return runtime;
    }

    /** The runtime's store, for a test that puts messages into a session as a turn would. */
    public SessionStore store() {
        return store;
    }

    public SessionManagement management() {
        return management;
    }

    /** A session of {@code user}, working in {@code workingDir} when one is given. */
    public ManagedSession open(String user, String workingDir) {
        return open(user, workingDir == null ? Map.of() : Map.of(Session.WORKING_DIRECTORY, workingDir));
    }

    /** A session of {@code user} on the stored agent of that id. */
    public ManagedSession openOn(String agentId, String user) {
        return open(user, Map.of(ManagedSession.AGENT_ID, agentId));
    }

    private ManagedSession open(String user, Map<String, Object> metadata) {
        SessionId id = SessionId.of(UUID.randomUUID().toString());
        store.insert(new Session(id, UserId.of(user), Optional.empty(), HELPER, metadata,
                Instant.parse("2026-11-01T00:00:00Z")));
        ManagedSession opened = management.getSession(id);
        org.mockito.Mockito.clearInvocations(management);
        return opened;
    }
}
