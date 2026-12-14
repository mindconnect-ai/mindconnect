package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.llmtrace.LlmCallTracePlugin;
import ai.mindconnect.agent.admin.session.CallerSessionAccess;
import ai.mindconnect.agent.admin.session.SessionCostService;
import ai.mindconnect.agent.admin.service.SessionServiceStub;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.tools.todo.adapter.memory.InMemoryTodoListRepository;
import ai.mindconnect.agent.plugin.llmtrace.adapter.memory.InMemoryLlmCallTraceRepository;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.api.service.auth.CurrentUserResolver;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The usage, memory, traces and todos dialogs open a session for its owner
 * and for an admin of its namespace; anybody else gets what a session that
 * does not exist gets. In the open default namespace, where every signed-in
 * user is an admin, that does not reach other users' sessions while sign-in
 * is on.
 */
class SessionDialogAccessTest {

    private static final Namespace TEAM = new Namespace("team");
    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final UserId CAROL = UserId.of("carol");
    private static final SessionId ALICES = SessionId.of("s-alice");
    private static final SessionId BOBS = SessionId.of("s-bob");

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private InMemoryLlmCallTraceRepository traceRepository;
    private SessionUiService sessionUiService;
    private SessionTraceUiService sessionTraceUiService;
    private SessionUsageUiService sessionUsageUiService;
    private SessionFileUiService sessionFileUiService;
    private TraceId alicesCall;
    private TraceId bobsCall;

    @BeforeEach
    void setUp() {
        NamespaceService namespaceService = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        namespaceService.create(TEAM.value(), "Team", CAROL);
        namespaceService.invite(TEAM, CAROL, namespaceService.actor(ALICE).email(), NamespaceRole.USER);
        namespaceService.invite(TEAM, CAROL, namespaceService.actor(BOB).email(), NamespaceRole.USER);
        build(namespaceService, TEAM, true);
    }

    /** The services, with Alice's and Bob's session in {@code namespace}. */
    private void build(NamespaceService namespaceService, Namespace namespace, boolean authEnabled) {
        ScopeSupplier scope = ScopeSupplier.withHome(namespace);
        traceRepository = new InMemoryLlmCallTraceRepository(LlmCallTracePlugin.MAX_PER_SESSION.defaultValue(), scope);
        var sessions = new InMemorySessionRepository(scope);
        var messages = new InMemorySessionMessageRepository(scope, Clock.systemUTC());
        SessionManagement management = new RepositorySessionManagement(sessions, new DefaultSessionStore(sessions, messages),
                new InMemoryAgentRepository(scope), SessionDirectoryPolicy.unrestricted(),
                LifecycleWithoutRuntime.over(sessions), ScopeSupplier.local());
        var store = new DefaultSessionStore(sessions, messages);
        store.insert(new Session(ALICES, ALICE, Optional.empty(), HELPER, Map.of(), Instant.parse("2026-11-01T00:00:00Z")));
        store.insert(new Session(BOBS, BOB, Optional.empty(), HELPER, Map.of(), Instant.parse("2026-11-01T00:00:00Z")));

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
        // The installation's rules, as the runtime has them; without sign-in the open default namespace's users oversee.
        registry.set(ai.mindconnect.namespace.access.plugin.AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, !authEnabled);
        registry.install(new ai.mindconnect.namespace.access.plugin.AccessPlugin());
        registry.start();

        var sessionService = new SessionServiceStub()
                .session(ALICES, SessionUsage.NONE)
                .session(BOBS, SessionUsage.NONE);
        var costs = new SessionCostService(sessionService,
                new ai.mindconnect.llm.management.service.DefaultLlmCostService(new InMemoryLlmPriceRepository(
                        TenantScope.local()), new InMemoryLlmConfigRepository(TenantScope.local())));
        var access = new CallerSessionAccess(new SessionAccess(registry, new CallerAccess(registry)),
                currentCaller());
        InMemoryLlmCallTraceRepository traces = traceRepository;
        sessionUiService = new SessionUiService(registry,
                new TodoListService(new InMemoryTodoListRepository(scope)), access);
        sessionTraceUiService = new SessionTraceUiService(registry, () -> Optional.of(traces), costs, access);
        sessionUsageUiService = new SessionUsageUiService(registry, costs, access);
        sessionFileUiService = new SessionFileUiService(new SessionOwnership(registry), currentCaller(),
                UserHome.none(), Optional::empty);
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
    void in_the_open_default_namespace_each_signed_in_user_opens_only_their_own_sessions() {
        build(new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT), Namespace.DEFAULT, true);

        caller.set(ALICE);
        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(200);
        assertThat(statusesOf(BOBS, bobsCall)).as("being admin of the configuration is not seeing Bob's session")
                .containsOnly(404);
        caller.set(BOB);
        assertThat(statusesOf(BOBS, bobsCall)).containsOnly(200);
        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(404);
    }

    @Test
    void in_the_open_default_namespace_without_sign_in_the_one_user_still_opens_every_session() {
        build(new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT), Namespace.DEFAULT, false);

        caller.set(ALICE);
        assertThat(statusesOf(BOBS, bobsCall)).containsOnly(200);
    }

    @Test
    void once_the_default_namespace_names_its_admins_an_admin_opens_every_session_again() {
        Email carols = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT)
                .actor(CAROL).email();
        build(new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT, Clock.systemUTC(),
                List.of(), id -> Optional.empty(), DefaultNamespaceService.DEFAULT_EMAIL_DOMAIN, List.of(carols)),
                Namespace.DEFAULT, true);

        caller.set(CAROL);
        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(200);
    }

    @Test
    void the_files_are_for_the_owner_alone_not_even_for_an_admin_who_opens_the_other_dialogs() {
        caller.set(CAROL);

        assertThat(statusesOf(ALICES, alicesCall)).containsOnly(200);
        assertThat(status(() -> sessionFileUiService.browse(ALICES.value(), true))).isEqualTo(404);
    }

    @Test
    void a_call_of_another_session_is_not_shown_under_ones_own() {
        caller.set(ALICE);

        assertThat(status(() -> sessionTraceUiService.detail(ALICES.value(), bobsCall.value()))).isEqualTo(404);
    }

    @Test
    void a_stranger_cannot_clear_the_todos_or_compress_the_memory() {
        caller.set(BOB);

        assertThat(status(() -> sessionUiService.clearTodos(ALICES.value()))).isEqualTo(404);
        assertThat(status(() -> sessionUiService.compressMemory(ALICES.value()))).isEqualTo(404);
    }

    /** What each dialog of the session answers the caller, in the order they are listed. */
    private List<Integer> statusesOf(SessionId sessionId, TraceId call) {
        String id = sessionId.value();
        List<Supplier<Object>> answers = List.of(
                () -> sessionUsageUiService.sessionUsage(id, true),
                () -> sessionUiService.workingMemory(id, null, true),
                () -> sessionUiService.compressMemory(id),
                () -> sessionTraceUiService.list(id, true),
                () -> sessionTraceUiService.tracesTable(id, null, null, null, null),
                () -> sessionTraceUiService.searchTraces(id, Map.of("q", "")),
                () -> sessionTraceUiService.detail(id, call.value()),
                () -> sessionUiService.todos(id, true),
                () -> sessionUiService.clearTodos(id));
        return answers.stream().map(SessionDialogAccessTest::status).toList();
    }

    /** The status the screens answer with: 200, or 404 for a session not found. */
    private static int status(Supplier<Object> answer) {
        try {
            answer.get();
            return 200;
        } catch (DomainException e) {
            assertThat(e.code()).isEqualTo("NOT_FOUND");
            return 404;
        }
    }

    private TraceId trace(SessionId sessionId) {
        TraceId id = TraceId.random();
        traceRepository.save(new LlmCallTrace(id, new TraceContext(sessionId, TurnId.of("turn-1"), null, 0, "helper"),
                Instant.parse("2026-11-01T00:00:00Z"), 10, "default", "model", 1, 1, 0, 0, "stop",
                "{}", List.of(), null, null, null));
        return id;
    }

    private CurrentCaller currentCaller() {
        CurrentUserResolver resolver = () -> Optional.ofNullable(caller.get());
        return new CurrentCaller(() -> Optional.of(resolver), true, "dev");
    }
}
