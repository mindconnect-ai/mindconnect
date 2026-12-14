package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.DirectoryPlugin;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The stateless services check access themselves, as a client without a handle reaches them: the turns, the
 * runtime's sessions, a session's working memory and own directory, and the users' own tools. Anna owns the
 * session; Ben, another user of the namespace, reaches nothing of it; Carol, the namespace's admin, reads it but
 * does not change it; the system reaches everything, and nobody nothing.
 */
@Timeout(60)
class StatelessServiceAccessTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final UserId CAROL = UserId.of("carol");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");

    private ManagementRuntime runtime() {
        ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        return runtime;
    }

    private static SessionId annasSession(ManagementRuntime runtime) {
        return runtime.runIn(AS_ANNA, () -> runtime.get(SessionManagement.class)
                .createSession(SessionSpec.of(ASSISTANT)).id());
    }

    @Test
    void another_user_reaches_no_turn_of_the_session_and_its_turn_is_unknown_to_them() {
        try (ManagementRuntime runtime = runtime()) {
            TurnService turns = runtime.get(TurnService.class);
            SessionId annas = annasSession(runtime);
            TurnId done = runtime.runIn(AS_ANNA, () -> turns.run(TurnRequest.text(annas, "Hello?")).id());
            CompletableFuture<Void> release = new CompletableFuture<>();
            model.hold(release).answer("Late.");
            TurnId running = runtime.runIn(AS_ANNA, () -> turns.submit(TurnRequest.text(annas, "Wait."),
                    TurnListener.NOBODY));
            runtime.runIn(AS_ANNA, () -> turns.submit(TurnRequest.text(annas, "Then this."), TurnListener.NOBODY));

            runtime.runIn(AS_BEN, () -> {
                for (ThrowingCallable call : List.<ThrowingCallable>of(
                        () -> turns.submit(TurnRequest.text(annas, "Mine now"), TurnListener.NOBODY),
                        () -> turns.submitResume(annas, List.of()),
                        () -> turns.getMessages(annas, done),
                        () -> turns.getWaitingMessages(annas),
                        () -> turns.withdrawAllMessages(annas),
                        () -> turns.getOpenInterruptions(annas),
                        () -> turns.findUnfinishedTurn(annas),
                        () -> turns.getSessionStatus(annas))) {
                    assertThatThrownBy(call).isInstanceOf(IllegalArgumentException.class)
                            .isNotInstanceOf(AccessDeniedException.class)
                            .hasMessage("There is no session " + annas.value());
                }
                for (ThrowingCallable call : List.<ThrowingCallable>of(
                        () -> turns.steer(running, List.of(ContentPart.text("Stop."))),
                        () -> turns.submitResume(running, List.of()),
                        () -> turns.awaitStandstill(done),
                        () -> turns.listen(running, TurnListener.NOBODY))) {
                    assertThatThrownBy(call).isInstanceOf(IllegalArgumentException.class)
                            .isNotInstanceOf(AccessDeniedException.class)
                            .hasMessageStartingWith("There is no turn ");
                }
                assertThat(turns.findTurn(done)).isEmpty();
                assertThat(turns.findTurn(running)).isEmpty();
                turns.cancel(running);
            });

            assertThat(runtime.runIn(AS_ANNA, () -> turns.awaitStandstill(running, Duration.ofMillis(300)).standsStill()))
                    .as("still running: Ben's cancel did nothing").isFalse();
            assertThat(runtime.runIn(AS_ANNA, () -> turns.getWaitingMessages(annas))).hasSize(1);
            runtime.runIn(AS_ANNA, () -> turns.cancel(running));
            Turn cancelled = runtime.runIn(AS_ANNA, () -> turns.awaitStandstill(running));
            release.complete(null);
            assertThat(cancelled.status()).isEqualTo(TurnStatus.CANCELLED);
            assertThat(runtime.runIn(AS_ANNA, () -> turns.awaitIdle(annas))).isEqualTo(SessionStatus.IDLE);
        }
    }

    @Test
    void the_owner_the_system_and_a_reader_reach_what_their_right_lets_them_and_nobody_nothing() {
        try (ManagementRuntime runtime = runtime()) {
            TurnService turns = runtime.get(TurnService.class);
            SessionId annas = annasSession(runtime);

            Turn owners = runtime.runIn(AS_ANNA, () -> turns.run(TurnRequest.text(annas, "Hello?")));
            assertThat(owners.text()).isEqualTo("Answered.");
            assertThat(runtime.runIn(AS_ANNA, () -> turns.getMessages(annas, owners.id()))).hasSize(2);

            Turn systems = runtime.runIn(AS_SYSTEM, () -> turns.run(TurnRequest.text(annas, "A job asks")));
            assertThat(systems.text()).isEqualTo("Answered.");

            runtime.runIn(AS_CAROL, () -> {
                assertThat(turns.findTurn(owners.id())).isPresent();
                assertThat(turns.getMessages(annas, owners.id())).hasSize(2);
                assertThat(turns.getWaitingMessages(annas)).isEmpty();
                assertThat(turns.getOpenInterruptions(annas)).isEmpty();
                assertThat(turns.getSessionStatus(annas)).isEqualTo(SessionStatus.IDLE);
                assertThat(turns.awaitStandstill(owners.id()).id()).isEqualTo(owners.id());
                for (ThrowingCallable call : List.<ThrowingCallable>of(
                        () -> turns.submit(TurnRequest.text(annas, "Admin here?"), TurnListener.NOBODY),
                        () -> turns.steer(owners.id(), List.of(ContentPart.text("Stop."))),
                        () -> turns.submitResume(owners.id(), List.of()),
                        () -> turns.submitResume(annas, List.of()),
                        () -> turns.withdrawMessage(annas, "any"),
                        () -> turns.cancel(owners.id()))) {
                    assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
                }
            });

            runtime.runIn(AS_NOBODY, () -> {
                assertThatThrownBy(() -> turns.submit(TurnRequest.text(annas, "Anyone?"), TurnListener.NOBODY))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(turns.findTurn(owners.id())).isEmpty();
            });
        }
    }

    @Test
    void the_sessions_of_the_runtime_are_read_and_opened_as_the_right_lets() {
        try (ManagementRuntime runtime = runtime()) {
            SessionService sessions = runtime.get(SessionService.class);
            SessionId annas = annasSession(runtime);

            runtime.runIn(AS_BEN, () -> {
                assertThat(sessions.findSession(annas)).isEmpty();
                assertThat(sessions.getSessions(ANNA)).isEmpty();
                assertThatThrownBy(() -> sessions.getMessages(annas)).isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("There is no session " + annas.value());
                assertThatThrownBy(() -> sessions.getUsage(annas, true)).isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> sessions.changeAgent(annas, ASSISTANT))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> sessions.createSession(SessionSpec.of(ANNA, ASSISTANT)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> sessions.createSession(SessionSpec.of(BEN, ASSISTANT).childOf(annas)))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThat(sessions.createSession(SessionSpec.of(BEN, ASSISTANT)).userId()).isEqualTo(BEN);
            });
            runtime.runIn(AS_CAROL, () -> {
                assertThat(sessions.findSession(annas)).isPresent();
                assertThat(sessions.getMessages(annas)).isEmpty();
                assertThatThrownBy(() -> sessions.changeAgent(annas, ASSISTANT))
                        .isInstanceOf(AccessDeniedException.class);
            });
            runtime.runIn(AS_NOBODY, () -> assertThatThrownBy(() -> sessions.createSession(SessionSpec.of(ASSISTANT)))
                    .isInstanceOf(AccessDeniedException.class));
            assertThat(runtime.runIn(AS_SYSTEM, () -> sessions.changeAgent(annas, ASSISTANT)).id()).isEqualTo(annas);
        }
    }

    @Test
    void working_memory_and_own_directory_need_the_right_to_read_compressing_the_right_to_write() {
        try (ManagementRuntime runtime = runtime()) {
            SessionWorkspaceManagement workspace = runtime.get(SessionWorkspaceManagement.class);
            SessionId annas = annasSession(runtime);
            runtime.runIn(AS_ANNA, () -> runtime.get(TurnService.class).run(TurnRequest.text(annas, "Hello?")));

            runtime.runIn(AS_ANNA, () -> {
                assertThat(workspace.getWorkingMemory(annas)).isNotNull();
                assertThat(workspace.compress(annas)).isGreaterThanOrEqualTo(0);
                assertThat(workspace.getOwnDirectory(annas)).isEmpty();
            });
            runtime.runIn(AS_BEN, () -> {
                for (ThrowingCallable call : List.<ThrowingCallable>of(() -> workspace.getWorkingMemory(annas),
                        () -> workspace.compress(annas), () -> workspace.getOwnDirectory(annas))) {
                    assertThatThrownBy(call).isInstanceOf(IllegalArgumentException.class)
                            .hasMessage("There is no session " + annas.value());
                }
            });
            runtime.runIn(AS_CAROL, () -> {
                assertThat(workspace.getWorkingMemory(annas)).isNotNull();
                assertThatThrownBy(() -> workspace.compress(annas)).isInstanceOf(AccessDeniedException.class);
            });
            runtime.runIn(AS_NOBODY, () -> assertThatThrownBy(() -> workspace.compress(annas))
                    .isInstanceOf(IllegalArgumentException.class));
        }
    }

    @Test
    void another_users_tools_are_changed_only_by_the_namespace_admin_and_the_system() {
        try (ManagementRuntime runtime = runtime()) {
            UserToolService tools = runtime.get(UserToolService.class);
            UserToolId id = UserToolId.of("none");

            assertThat(runtime.runIn(AS_ANNA, () -> tools.getUserTools(ANNA))).isEmpty();
            runtime.runIn(AS_BEN, () -> {
                for (ThrowingCallable call : List.<ThrowingCallable>of(() -> tools.getUserTools(ANNA),
                        () -> tools.create(ANNA, NewUserTool.of("group:mcp/orders")),
                        () -> tools.setEnabled(ANNA, id, false), () -> tools.delete(ANNA, id))) {
                    assertThatThrownBy(call).isInstanceOf(AccessDeniedException.class);
                }
            });
            assertThat(runtime.runIn(AS_CAROL, () -> tools.getUserTools(ANNA))).isEmpty();
            assertThat(runtime.runIn(AS_CAROL, () -> tools.delete(ANNA, id))).isFalse();
            assertThat(runtime.runIn(AS_SYSTEM, () -> tools.delete(ANNA, id))).isFalse();
            runtime.runIn(AS_NOBODY, () -> assertThatThrownBy(() -> tools.getUserTools(ANNA))
                    .isInstanceOf(AccessDeniedException.class));
        }
    }

    @Test
    void without_a_handle_the_directories_change_only_where_users_may_choose_them() {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).userHomes()
                .setting(DirectoryPlugin.CHOICE, false).build()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            SessionManagement sessions = runtime.get(SessionManagement.class);
            SessionId annas = annasSession(runtime);
            SessionDirectories given = runtime.runIn(AS_ANNA, () -> sessions.getSession(annas).directories());
            Optional<String> own = runtime.runIn(AS_ANNA, () ->
                    runtime.get(SessionWorkspaceManagement.class).getOwnDirectory(annas));
            assertThat(own).isPresent();

            Supplier<Object> none = () -> sessions.changeDirectories(annas, SessionDirectories.NONE);
            assertThatThrownBy(() -> runtime.runIn(AS_ANNA, none)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("switched off");
            assertThatThrownBy(() -> runtime.runIn(AS_ANNA, () -> sessions.changeDirectories(annas,
                    given.withAdditionalDirectories(List.of(data))))).isInstanceOf(IllegalArgumentException.class);
            assertThat(runtime.runIn(AS_ANNA, () -> sessions.changeDirectories(annas, given)).directories())
                    .as("nothing chosen, nothing refused").isEqualTo(given);
        }
    }
}
