package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.adminui.service.CallerSessionAccess;
import ai.mindconnect.adminui.service.SessionCostService;
import ai.mindconnect.adminui.service.SessionRuntimeStub;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.management.RepositorySessionManagement;
import ai.mindconnect.agent.management.SessionLifecycle;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.todo.adapter.memory.InMemoryTodoListRepository;
import ai.mindconnect.agent.trace.adapter.memory.InMemoryLlmCallTraceRepository;
import ai.mindconnect.agent.trace.domain.LlmCallTrace;
import ai.mindconnect.agent.trace.domain.TraceContext;
import ai.mindconnect.agent.trace.domain.TraceId;
import ai.mindconnect.agentrest.auth.CurrentUserResolver;
import ai.mindconnect.agentrest.auth.CurrentUsers;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The usage, memory, traces and todos dialogs open a session for its owner
 * and for an admin of its namespace; anybody else gets what a session that
 * does not exist gets.
 */
class SessionDialogAccessTest {

    private static final Namespace TEAM = new Namespace("team");
    private static final AgentDefinition HELPER = new AgentDefinition("helper", "Helps.", "You help.",
            ModelSettings.NONE, List.of(), 5, Map.of());
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId CAROL = UserId.of("carol");
    private static final SessionId ALICES = SessionId.of("s-alice");
    private static final SessionId BOBS = SessionId.of("s-bob");

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private final InMemoryLlmCallTraceRepository traceRepository =
            new InMemoryLlmCallTraceRepository(LlmCallTracePlugin.MAX_PER_SESSION.defaultValue(), ScopeSupplier.fixed(TEAM));
    private SessionUiController sessionUiController;
    private SessionUsageUiController sessionUsageUiController;
    private TraceId alicesCall;
    private TraceId bobsCall;

    @BeforeEach
    void setUp() {
        ScopeSupplier scope = ScopeSupplier.fixed(TEAM);
        var sessions = new InMemorySessionRepository(scope);
        var messages = new InMemorySessionMessageRepository(scope, java.time.Clock.systemUTC());
        SessionManagement management = new RepositorySessionManagement(sessions, new DefaultSessionStore(sessions, messages),
                new InMemoryAgentRepository(scope), SessionDirectoryPolicy.unrestricted(), List.of(),
                new SessionLifecycle(sessions, session -> Optional.empty(), session -> List.of(),
                        request -> { throw new UnsupportedOperationException("no turns here"); }));
        var store = new DefaultSessionStore(sessions, messages);
        store.create(new Session(ALICES, ALICE, Optional.empty(), HELPER, Map.of(), Instant.parse("2026-11-01T00:00:00Z")));
        store.create(new Session(BOBS, BOB, Optional.empty(), HELPER, Map.of(), Instant.parse("2026-11-01T00:00:00Z")));

        NamespaceService namespaceService = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        namespaceService.create(TEAM.value(), "Team", CAROL);
        namespaceService.invite(TEAM, CAROL, namespaceService.actor(ALICE).email(), NamespaceRole.USER);
        namespaceService.invite(TEAM, CAROL, namespaceService.actor(BOB).email(), NamespaceRole.USER);

        alicesCall = trace(ALICES);
        bobsCall = trace(BOBS);

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> management);
        registry.provide(NamespaceService.class, () -> namespaceService);
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(ObjectMapper.class, ObjectMapper::new);
        // The usage of one session never asks for agents.
        registry.provide(AgentManagement.class, () -> (AgentManagement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{AgentManagement.class}, (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                }));
        registry.provide(MemoryInspection.class, () -> sessionId ->
                new WorkingMemory("You help.", 3, Optional.empty(), List.of(), 3, OptionalInt.empty()));
        registry.provide(MemoryCompaction.class, () -> sessionId -> 0);
        registry.start();

        var runtime = new SessionRuntimeStub()
                .session(ALICES, SessionUsage.NONE, SessionUsage.NONE)
                .session(BOBS, SessionUsage.NONE, SessionUsage.NONE)
                .runtime();
        var costs = new SessionCostService(runtime, new InMemoryLlmPriceRepository(LlmScopeSupplier.local()),
                new InMemoryLlmConfigRepository(LlmScopeSupplier.local()));
        var access = new CallerSessionAccess(new SessionAccess(registry), currentUsers());
        sessionUiController = new SessionUiController(registry,
                new TodoListService(new InMemoryTodoListRepository(scope)), traceRepository, costs, access);
        sessionUsageUiController = new SessionUsageUiController(registry, costs, access);
    }

    @Test
    void the_owner_opens_every_dialog_of_their_session() {
        caller.set(ALICE);

        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(200);
    }

    @Test
    void another_user_of_the_namespace_finds_no_such_session() {
        caller.set(BOB);

        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(404);
    }

    @Test
    void an_admin_of_the_namespace_opens_every_dialog_of_somebody_elses_session() {
        caller.set(CAROL);

        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(200);
    }

    @Test
    void a_call_of_another_session_is_not_shown_under_ones_own() {
        caller.set(ALICE);

        assertThat(sessionUiController.getTrace(ALICES.value(), bobsCall.value()).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void a_stranger_cannot_clear_the_todos_or_compress_the_memory() {
        caller.set(BOB);

        assertThat(sessionUiController.clearTodos(ALICES.value()).getStatusCode().value()).isEqualTo(404);
        assertThat(sessionUiController.compressMemory(ALICES.value()).getStatusCode().value()).isEqualTo(404);
    }

    /** What each dialog of the session answers the caller, in the order they are listed. */
    private List<Integer> statusesOf(SessionId sessionId, TraceId call) {
        String id = sessionId.value();
        List<ResponseEntity<?>> answers = List.of(
                sessionUsageUiController.sessionUsage(id, true),
                sessionUiController.getMemory(id, null, true),
                sessionUiController.compressMemory(id),
                sessionUiController.getTraces(id, true),
                sessionUiController.tracesTable(id, null, null, null, null),
                sessionUiController.searchTraces(id, Map.of("q", "")),
                sessionUiController.getTrace(id, call.value()),
                sessionUiController.getTodos(id, true),
                sessionUiController.clearTodos(id));
        return answers.stream().map(answer -> answer.getStatusCode().value()).toList();
    }

    private TraceId trace(SessionId sessionId) {
        TraceId id = TraceId.random();
        traceRepository.save(new LlmCallTrace(id, new TraceContext(sessionId, "turn-1", null, 0, "helper"),
                Instant.parse("2026-11-01T00:00:00Z"), 10, "default", "model", 1, 1, 0, 0, "stop",
                "{}", List.of(), null, null, null));
        return id;
    }

    private CurrentUsers currentUsers() {
        var beans = new StaticListableBeanFactory();
        beans.addBean("resolver", (CurrentUserResolver) () -> Optional.ofNullable(caller.get()));
        return new CurrentUsers(beans.getBeanProvider(CurrentUserResolver.class), true, "dev");
    }
}
