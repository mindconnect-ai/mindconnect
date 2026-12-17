package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.user.port.in.UserToolService;

/** One runtime on files for several users and namespaces, with a model the test speaks for. */
@Timeout(30)
class UsersAndNamespacesTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");
    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace GLOBEX = new Namespace("globex");
    private static final String ORDER_STATUS_NAME = "order_status";
    /** A tool of the program's own that the assistant does not name: it reaches a session as a user's own. */
    private static final Tool ORDER_STATUS = Tool.of(ORDER_STATUS_NAME, "The status of an order.",
            Schema.object().prop("order", Schema.string()).require("order"), arguments -> "shipped");

    @TempDir
    Path data;

    /** Answers every turn the same; the title a session gets after its first turn has a script of its own. */
    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.")
            .forRequests(request -> request.turnId().value().startsWith("session-title"),
                    new ScriptedModel().alwaysAnswer("A title"));

    private LocalManagementRuntime runtime() {
        return new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data).tool(ORDER_STATUS).build();
    }

    @Test
    void a_registry_tool_is_offered_to_an_agent_that_names_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> {
                Session session = SessionRuntimeUnderneath.of(runtime)
                        .sessionService().createSession(SessionSpec.of(ANNA, ASSISTANT.withTools(List.of(ORDER_STATUS_NAME))));
                SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "What is the status of order A-1002?");
            });

            assertThat(model.requests().getLast().tools()).extracting(ToolDefinition::name).contains(ORDER_STATUS_NAME);
        }
    }

    @Test
    void a_registry_tool_with_the_name_of_a_tool_of_the_class_path_is_refused() {
        Tool bash = Tool.of("bash", "Not the real bash.", Schema.object(), arguments -> "");

        assertThatThrownBy(() -> new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(bash).build())
                .hasStackTraceContaining("There is a tool named 'bash' already");
    }

    /** A tool users may add only once acme's admins let them: it changes nothing, but it is no reader of the default set. */
    private static void usersMayAddOrderStatus(LocalManagementRuntime runtime) {
        runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> runtime.get(ToolRepository.class)
                .save(ORDER_STATUS_NAME, ToolSettings.none().withUsersMayAdd(true)));
    }

    @Test
    void a_tool_users_may_not_add_stays_out_of_the_users_session() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.get(UserToolService.class).create(ANNA, NewUserTool.of(ORDER_STATUS_NAME));

            assertThat(offered(runtime, Scope.of(ACME, ANNA))).doesNotContain(ORDER_STATUS_NAME);
        }
    }

    @Test
    void a_tool_a_user_enabled_is_offered_in_that_users_session_and_not_in_another_users() {
        try (LocalManagementRuntime runtime = runtime()) {
            usersMayAddOrderStatus(runtime);
            runtime.get(UserToolService.class).create(ANNA, NewUserTool.of(ORDER_STATUS_NAME));

            assertThat(offered(runtime, Scope.of(ACME, ANNA))).contains(ORDER_STATUS_NAME);
            assertThat(offered(runtime, Scope.of(ACME, BOB))).doesNotContain(ORDER_STATUS_NAME);
        }
    }

    @Test
    void a_tool_the_user_disabled_is_no_longer_offered() {
        try (LocalManagementRuntime runtime = runtime()) {
            UserTool orderStatus = runtime.get(UserToolService.class)
                    .create(ANNA, NewUserTool.of(ORDER_STATUS_NAME));

            runtime.get(UserToolService.class).setEnabled(ANNA, orderStatus.id(), false);

            assertThat(offered(runtime, Scope.of(ACME, ANNA))).doesNotContain(ORDER_STATUS_NAME);
        }
    }

    @Test
    void a_tool_a_user_enabled_is_still_offered_after_a_rebuild_on_the_same_data_directory() {
        try (LocalManagementRuntime before = runtime()) {
            usersMayAddOrderStatus(before);
            before.get(UserToolService.class).create(ANNA, NewUserTool.of(ORDER_STATUS_NAME));
        }

        try (LocalManagementRuntime after = runtime()) {
            assertThat(offered(after, Scope.of(ACME, ANNA))).contains(ORDER_STATUS_NAME);
        }
    }

    @Test
    void a_session_of_one_namespace_does_not_exist_in_another() {
        try (LocalManagementRuntime runtime = runtime()) {
            Session inAcme = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> open(runtime, ANNA));

            assertThatThrownBy(() -> runtime.scopeSupplier().runIn(Scope.of(GLOBEX, ANNA),
                    () -> runtime.get(SessionManagement.class).getSession(inAcme.id())))
                    .isInstanceOf(NotFoundException.class);
            assertThat(runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> runtime.get(SessionManagement.class).getSession(inAcme.id())))
                    .isNotNull();
        }
    }

    @Test
    void the_same_session_id_in_two_namespaces_is_two_sessions() throws IOException {
        SessionId sameId;
        try (LocalManagementRuntime runtime = runtime()) {
            sameId = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> {
                Session session = open(runtime, ANNA);
                SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Question in acme");
                return session.id();
            });
        }
        // What acme holds, copied to globex: from here on both namespaces have a session of that id.
        copy(data.resolve(ACME.value()), data.resolve(GLOBEX.value()));

        try (LocalManagementRuntime runtime = runtime()) {
            runtime.scopeSupplier().runIn(Scope.of(GLOBEX, ANNA), () -> {
                SessionRuntimeUnderneath.of(runtime).turnService().ask(sameId, "Question in globex");
            });

            assertThat(runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> said(runtime, sameId)))
                    .contains("Question in acme").doesNotContain("Question in globex");
            assertThat(runtime.scopeSupplier().runIn(Scope.of(GLOBEX, ANNA), () -> said(runtime, sameId)))
                    .contains("Question in acme", "Question in globex");
        }
    }

    @Test
    void a_call_outside_a_scope_works_in_the_namespace_local() {
        try (LocalManagementRuntime runtime = runtime()) {
            Session unscoped = open(runtime, ANNA);

            assertThat(runtime.scopeSupplier().runIn(Scope.local(), () -> runtime.get(SessionManagement.class).getSession(unscoped.id())))
                    .isNotNull();
            assertThatThrownBy(() -> runtime.scopeSupplier().runIn(Scope.of(ACME),
                    () -> runtime.get(SessionManagement.class).getSession(unscoped.id())))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Test
    void a_subscriber_hears_the_sessions_of_its_user_in_the_namespace_it_listens_in_and_nobody_elses()
            throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            List<SessionId> heard = new CopyOnWriteArrayList<>();
            try (Subscription subscription = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA),
                    () -> runtime.get(SessionManagement.class).listen(ANNA, event -> heard.add(event.sessionId())))) {
                Session annaInGlobex = runtime.scopeSupplier().runIn(Scope.of(GLOBEX, ANNA), () -> asked(runtime, ANNA));
                Session bobInAcme = runtime.scopeSupplier().runIn(Scope.of(ACME, BOB), () -> asked(runtime, BOB));
                Session annaInAcme = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> asked(runtime, ANNA));
                awaitHeard(heard, annaInAcme.id());

                assertThat(heard).contains(annaInAcme.id()).doesNotContain(annaInGlobex.id(), bobInAcme.id());
            }
        }
    }

    @Test
    void a_user_recorded_through_the_user_service_is_listed_after_a_rebuild() {
        try (LocalManagementRuntime before = runtime()) {
            before.userService().recordLogin(ANNA, "anna", "test", "Anna", "anna@example.com");
        }

        try (LocalManagementRuntime after = runtime()) {
            assertThat(after.userService().getUsers()).extracting(User::id).contains(ANNA);
        }
    }

    @Test
    void a_namespace_created_through_the_namespace_service_is_listed_after_a_rebuild() {
        try (LocalManagementRuntime before = runtime()) {
            before.namespaceService().create(ACME.value(), "Acme", ANNA);
        }

        try (LocalManagementRuntime after = runtime()) {
            assertThat(after.namespaceService().findNamespace(ACME)).isPresent();
        }
    }

    @Test
    void deleting_a_namespace_removes_its_folder_with_its_sessions() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.namespaceService().create(ACME.value(), "Acme", ANNA);
            runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> open(runtime, ANNA));
            assertThat(data.resolve(ACME.value())).exists();

            runtime.namespaceService().delete(ACME, ANNA);

            assertThat(data.resolve(ACME.value())).doesNotExist();
            assertThat(runtime.namespaceService().findNamespace(ACME)).isEmpty();
        }
    }

    /** The tools the model was offered in a new session of the scope's user, on its first turn. */
    private List<String> offered(LocalManagementRuntime runtime, Scope scope) {
        runtime.scopeSupplier().runIn(scope, () -> asked(runtime, scope.user()));
        return model.requests().getLast().tools().stream().map(ToolDefinition::name).toList();
    }

    private static Session asked(LocalManagementRuntime runtime, UserId user) {
        Session session = open(runtime, user);
        SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "What is the status of order A-1002?");
        return session;
    }

    private static Session open(LocalManagementRuntime runtime, UserId user) {
        return SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(user, ASSISTANT));
    }

    private static List<String> said(LocalManagementRuntime runtime, SessionId session) {
        return runtime.get(SessionManagement.class).getMessages(session).stream().map(message -> message.message().text()).toList();
    }

    private static void awaitHeard(List<SessionId> heard, SessionId... expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!heard.containsAll(List.of(expected)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.toList()) {
                Path target = to.resolve(from.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(file, target);
                }
            }
        }
    }
}
