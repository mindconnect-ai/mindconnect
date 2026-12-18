package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.out.AccessAuditListener;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.plugin.Plugin;

/**
 * The runtime asks the access policy wherever a scope reaches a session: through the session management a
 * view hands out, through {@code openExistingSession} and through the handles. A session a scope may not read does
 * not exist for it — never "access denied", which would tell it is there; one it may read but not change
 * refuses with {@link AccessDeniedException}.
 */
@Timeout(30)
class SessionAccessTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final UserId CAROL = UserId.of("carol");

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");

    private LocalManagementRuntime runtime(Plugin... plugins) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class);
        for (Plugin plugin : plugins) {
            builder.plugin(plugin);
        }
        LocalManagementRuntime runtime = builder.build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        return runtime;
    }

    private static SessionId annasSession(LocalManagementRuntime runtime) {
        try (ManagedSessionHandle session = runtime.in(Scope.of(ACME, ANNA)).openSession(SessionSpec.of(ASSISTANT))) {
            session.ask("Hello?");
            return session.sessionId();
        }
    }

    @Test
    void another_users_session_is_not_found_not_listed_and_not_touched_as_if_it_did_not_exist() {
        try (LocalManagementRuntime runtime = runtime()) {
            SessionId annas = annasSession(runtime);
            ManagementRuntime ben = runtime.in(Scope.of(ACME, BEN));
            SessionManagement sessions = ben.sessionManagement();

            assertThat(ben.openExistingSession(annas)).isEmpty();
            assertThat(sessions.findSession(annas)).isEmpty();
            assertThat(sessions.getSessions()).isEmpty();
            assertThat(sessions.getSessions(ANNA)).isEmpty();
            assertThat(sessions.getChildSessions(annas)).isEmpty();
            for (var call : List.<Runnable>of(() -> sessions.getSession(annas), () -> sessions.getMessages(annas),
                    () -> sessions.findAgent(annas),
                    () -> sessions.rename(annas, "Mine now"), () -> sessions.fork(annas),
                    () -> sessions.deleteMessagesFrom(annas, 0))) {
                assertThatThrownBy(call::run).isInstanceOf(NotFoundException.class)
                        .isNotInstanceOf(AccessDeniedException.class)
                        .hasMessage("There is no session " + annas.value());
            }
            sessions.delete(annas);

            assertThat(runtime.in(Scope.of(ACME, ANNA)).openExistingSession(annas)).as("still there").isPresent();
        }
    }

    @Test
    void a_user_opens_no_session_for_another_user_and_hears_no_other_users_sessions() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime ben = runtime.in(Scope.of(ACME, BEN));

            // Every door answers alike: the view opens through the session management, which refuses.
            assertThatThrownBy(() -> ben.openSession(SessionSpec.of(ANNA, ASSISTANT)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> ben.sessionManagement().createSession(SessionSpec.of(ANNA, ASSISTANT)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> ben.sessionManagement().listen(ANNA, event -> { }))
                    .isInstanceOf(AccessDeniedException.class);
            assertThat(runtime.in(Scope.system(ACME)).sessionManagement().getSessions()).isEmpty();
        }
    }

    @Test
    void the_owner_does_everything_with_their_own_session() {
        try (LocalManagementRuntime runtime = runtime()) {
            SessionId annas = annasSession(runtime);
            ManagementRuntime anna = runtime.in(Scope.of(ACME, ANNA));

            assertThat(anna.sessionManagement().getSessions()).extracting(ManagedSession::id).containsExactly(annas);
            assertThat(anna.sessionManagement().rename(annas, "Mine").title()).contains("Mine");
            try (ManagedSessionHandle session = anna.openExistingSession(annas).orElseThrow()) {
                assertThat(session.ask("Again?")).isEqualTo("Answered.");
                session.delete();
            }
            assertThat(anna.openExistingSession(annas)).isEmpty();
        }
    }

    @Test
    void the_namespace_admin_reads_and_deletes_another_users_session_but_does_not_write_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            SessionId annas = annasSession(runtime);
            ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));
            SessionManagement sessions = carol.sessionManagement();

            assertThat(sessions.getSessions()).extracting(ManagedSession::id).containsExactly(annas);
            assertThat(sessions.getMessages(annas)).isNotEmpty();
            assertThatThrownBy(() -> sessions.rename(annas, "Admin's")).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> sessions.fork(annas)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> carol.openSession(SessionSpec.of(ANNA, ASSISTANT)))
                    .isInstanceOf(AccessDeniedException.class);
            try (ManagedSessionHandle session = carol.openExistingSession(annas).orElseThrow()) {
                assertThat(session.getMessages()).isNotEmpty();
                assertThatThrownBy(() -> session.ask("Admin here?")).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> session.steer("Stop.")).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(session::cancel).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> session.rename("Admin's")).isInstanceOf(AccessDeniedException.class);
                session.delete();
            }
            assertThat(runtime.in(Scope.of(ACME, ANNA)).openExistingSession(annas)).isEmpty();
        }
    }

    @Test
    void a_turn_handle_of_a_scope_that_may_only_read_reads_and_waits_but_changes_nothing() {
        try (LocalManagementRuntime runtime = runtime()) {
            TurnId annasTurn;
            try (ManagedSessionHandle session = runtime.in(Scope.of(ACME, ANNA)).openSession(SessionSpec.of(ASSISTANT))) {
                annasTurn = session.run(SessionTurnRequest.text("Hello?")).id();
                TurnHandle own = session.findTurn(annasTurn).orElseThrow();
                assertThat(own.steer("Still there?")).as("the owner may write").isEqualTo(Steering.TURN_NOT_RUNNING);
                assertThat(session.withdrawMessage("none")).isFalse();
            }
            SessionId annas = runtime.in(Scope.system(ACME)).sessionManagement().getSessions().getFirst().id();

            try (ManagedSessionHandle session = runtime.in(Scope.of(ACME, CAROL)).openExistingSession(annas).orElseThrow()) {
                TurnHandle turn = session.findTurn(annasTurn).orElseThrow();
                assertThat(turn.getTurn().text()).isEqualTo("Answered.");
                assertThat(turn.getMessages()).extracting(TurnMessage::text).containsExactly("Hello?", "Answered.");
                assertThat(turn.awaitStandstill().id()).isEqualTo(annasTurn);
                assertThat(session.getWaitingMessages()).isEmpty();
                assertThat(session.getOpenInterruptions()).isEmpty();
                assertThat(session.findUnfinishedTurn()).isEmpty();
                for (var call : List.<Runnable>of(turn::cancel, () -> turn.steer(List.of(ContentPart.text("Stop."))),
                        () -> turn.steer("Stop."), () -> session.withdrawMessage("any"),
                        () -> session.submit(SessionTurnRequest.text("Admin here?"), TurnListener.NOBODY))) {
                    assertThatThrownBy(call::run).isInstanceOf(AccessDeniedException.class);
                }
            }
        }
    }

    @Test
    void with_the_setting_on_the_admin_also_writes_another_users_session() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class)
                .setting(AccessPlugin.ADMIN_WRITES_FOREIGN_SESSIONS, true).build()) {
            runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
            SessionId annas = annasSession(runtime);
            ManagementRuntime carol = runtime.in(Scope.of(ACME, CAROL));

            assertThat(carol.sessionManagement().rename(annas, "Checked").title()).contains("Checked");
            try (ManagedSessionHandle session = carol.openExistingSession(annas).orElseThrow()) {
                assertThat(session.ask("Admin here?")).isEqualTo("Answered.");
            }
            ManagedSessionHandle opened = carol.openSession(SessionSpec.of(ANNA, ASSISTANT));
            assertThat(opened.getSession().userId()).isEqualTo(ANNA);
        }
    }

    @Test
    void a_scope_without_a_user_is_the_system_and_reaches_every_session() {
        try (LocalManagementRuntime runtime = runtime()) {
            SessionId annas = annasSession(runtime);
            ManagementRuntime system = runtime.in(Scope.system(ACME));

            assertThat(system.sessionManagement().getSessions()).extracting(ManagedSession::id).containsExactly(annas);
            assertThat(system.sessionManagement().rename(annas, "By a job").title()).contains("By a job");
            try (ManagedSessionHandle session = system.openExistingSession(annas).orElseThrow()) {
                assertThat(session.ask("A job asks")).isEqualTo("Answered.");
                session.delete();
            }
        }
    }

    @Test
    void in_the_open_default_namespace_every_user_sees_their_own_sessions_alone_unless_the_setting_says_otherwise() {
        Scope anna = Scope.of(Namespace.DEFAULT, ANNA);
        Scope ben = Scope.of(Namespace.DEFAULT, BEN);
        try (LocalManagementRuntime runtime = runtime()) {
            SessionId annas = runtime.in(anna).openSession(SessionSpec.of(ASSISTANT)).sessionId();

            assertThat(runtime.in(ben).openExistingSession(annas)).isEmpty();
        }
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class)
                .setting(AccessPlugin.OPEN_DEFAULT_NAMESPACE_OVERSEERS, true).build()) {
            SessionId annas = runtime.in(anna).openSession(SessionSpec.of(ASSISTANT)).sessionId();

            assertThat(runtime.in(ben).openExistingSession(annas)).isPresent();
        }
    }

    @Test
    void every_decision_is_told_to_the_listeners_with_whether_it_reached_another_users_session() {
        List<AccessDecision> decisions = new CopyOnWriteArrayList<>();
        try (LocalManagementRuntime runtime = runtime(Plugin.of("audit", registry ->
                registry.contribute(AccessAuditListener.class, decisions::add)))) {
            SessionId annas = annasSession(runtime);
            decisions.clear();

            runtime.in(Scope.of(ACME, BEN)).openExistingSession(annas);
            runtime.in(Scope.of(ACME, CAROL)).openExistingSession(annas).orElseThrow().close();

            assertThat(decisions).anySatisfy(decision -> {
                assertThat(decision.who().is(BEN)).isTrue();
                assertThat(decision.allowed()).isFalse();
            });
            assertThat(decisions).anySatisfy(decision -> {
                assertThat(decision.who().is(CAROL)).isTrue();
                assertThat(decision.reachesForeignResource()).isTrue();
                assertThat(decision.what()).isEqualTo(AccessResource.Session.of(annas, ANNA));
            });
        }
    }

    @Test
    void opening_a_session_that_exists_asks_the_policy_once_and_each_read_through_the_handle_asks_the_turn_service_again() {
        List<AccessDecision> decisions = new CopyOnWriteArrayList<>();
        try (LocalManagementRuntime runtime = runtime(Plugin.of("audit", registry ->
                registry.contribute(AccessAuditListener.class, decisions::add)))) {
            SessionId annas = annasSession(runtime);
            decisions.clear();

            ManagedSessionHandle session = runtime.in(Scope.of(ACME, CAROL)).openExistingSession(annas).orElseThrow();

            assertThat(carols(decisions)).singleElement().satisfies(decision ->
                    assertThat(decision.what()).isEqualTo(AccessResource.Session.of(annas, ANNA)));
            session.getWaitingMessages();
            session.findUnfinishedTurn();
            assertThat(carols(decisions)).hasSize(3).allSatisfy(decision -> assertThat(decision.allowed()).isTrue());
        }
    }

    private static List<AccessDecision> carols(List<AccessDecision> decisions) {
        return decisions.stream().filter(decision -> decision.who().is(CAROL)).toList();
    }

    @Test
    void a_policy_a_plugin_provides_replaces_the_default_one() {
        AccessPolicy nobodyButTheSystem = (who, action, what) -> who.isSystem();
        try (LocalManagementRuntime runtime = runtime(Plugin.of("locked", registry ->
                registry.provide(AccessPolicy.class, () -> nobodyButTheSystem)))) {
            SessionId opened = runtime.in(Scope.system(ACME)).sessionManagement().createSession(SessionSpec.of(ANNA, ASSISTANT)).id();

            assertThat(runtime.in(Scope.of(ACME, ANNA)).openExistingSession(opened)).isEmpty();
            assertThat(runtime.in(Scope.system(ACME)).openExistingSession(opened)).isPresent();
        }
    }
}
