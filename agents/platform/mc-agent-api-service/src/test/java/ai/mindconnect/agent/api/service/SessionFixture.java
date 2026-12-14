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
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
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
    private final PluginRegistry registry;
    private final ManagementRuntime scoped = org.mockito.Mockito.mock(ManagementRuntime.class);
    private final LocalManagementRuntime runtime = org.mockito.Mockito.mock(LocalManagementRuntime.class);

    public SessionFixture() {
        var sessions = new InMemorySessionRepository(ScopeSupplier.withHome(new Namespace("test")));
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.withHome(new Namespace("test")), java.time.Clock.systemUTC());
        store = new DefaultSessionStore(sessions, messages);
        // A spy, so a test can look at what reached the management.
        // Without a runtime's hub: what the lifecycle says about a session, it hears itself.
        AtomicReference<SessionLifecycle> heard = new AtomicReference<>();
        SessionLifecycle lifecycle = new SessionLifecycle(sessions, ScopeSupplier.local(), session -> Optional.empty(),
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
                new InMemoryAgentRepository(ScopeSupplier.withHome(new Namespace("test"))), SessionDirectoryPolicy.unrestricted(),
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
        this.registry = registry;
        overTheRegistry();
    }

    /**
     * The management runtime over the registry, as session access asks it: the request's scope, the session
     * management, the access policy, and a session opened as a handle that knows its id — a test stubs
     * {@link #scoped()} for what the handle does.
     */
    private void overTheRegistry() {
        org.mockito.Mockito.when(runtime.in(org.mockito.ArgumentMatchers.any())).thenReturn(scoped);
        org.mockito.Mockito.when(runtime.find(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> registry.find(call.<Class<?>>getArgument(0)));
        org.mockito.Mockito.when(runtime.get(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> registry.get(call.<Class<?>>getArgument(0)));
        org.mockito.Mockito.when(runtime.scopeSupplier()).thenAnswer(call -> registry.find(ScopeSupplier.class)
                .filter(ThreadBoundScopeSupplier.class::isInstance).orElse(null));
        org.mockito.Mockito.when(runtime.scope()).thenAnswer(call -> registry.get(ScopeSupplier.class).get());
        for (ManagementRuntime each : java.util.List.of(runtime, scoped)) {
            org.mockito.Mockito.when(each.sessionManagement()).thenReturn(management);
            org.mockito.Mockito.when(each.openExistingSession(org.mockito.ArgumentMatchers.any()))
                    .thenAnswer(call -> store.findById(call.getArgument(0)).map(found -> {
                        ManagedSessionHandle handle = org.mockito.Mockito.mock(ManagedSessionHandle.class);
                        org.mockito.Mockito.when(handle.sessionId()).thenReturn(found.id());
                        return handle;
                    }));
        }
    }

    /** The plugin registry the runtime is over, for a service a test builds on it. */
    public PluginRegistry registry() {
        return registry;
    }

    /** The management runtime session access works on. */
    public LocalManagementRuntime runtime() {
        return runtime;
    }

    /** What {@code runtime()} and {@code runtime().in(scope)} hand out, to stub what a handle does. */
    public ManagementRuntime scoped() {
        return scoped;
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
