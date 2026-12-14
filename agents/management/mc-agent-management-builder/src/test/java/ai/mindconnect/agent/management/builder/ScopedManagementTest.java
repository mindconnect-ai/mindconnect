package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;

/**
 * The view {@code runtime.in(scope)} works in its scope on whatever thread calls it, without
 * {@code runIn}: its services, the sessions it opens and finds, and its listener. The handles it opens
 * are the runtime's. The view {@code runtime.current()} does all that in the calling thread's scope.
 */
@Timeout(30)
class ScopedManagementTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final UserId ANNA = UserId.of("anna");
    private static final Namespace ACME = new Namespace("acme");
    private static final Function<Interruption, InterruptionAnswer> APPROVE =
            interruption -> InterruptionAnswer.approve(interruption.id());

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");

    private ManagementRuntime runtime() {
        return withAcme(new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build());
    }

    /** The runtime with the namespace acme, which anna manages: she shapes its agents. */
    private static ManagementRuntime withAcme(ManagementRuntime runtime) {
        if (runtime.namespaceService().findNamespace(ACME).isEmpty()) {
            runtime.namespaceService().create(ACME.value(), "Acme", ANNA);
        }
        return runtime;
    }

    @Test
    void the_services_of_a_view_work_in_its_namespace_from_a_plain_thread() throws Exception {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));

            CompletableFuture.runAsync(() -> acme.agentManagement().create(ManagedAgent.of(ASSISTANT))).get();

            assertThat(acme.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(acme.agentManagement().findAgentByName("assistant")).isPresent();
            assertThat(runtime.in(Scope.local()).agentManagement().findAgentByName("assistant")).as("not in local").isEmpty();
            SessionId id = acme.openSession("assistant").sessionId();
            assertThat(acme.sessionManagement().findSession(id)).isPresent();
            assertThat(runtime.in(Scope.local()).sessionManagement().findSession(id)).as("not in local").isEmpty();
            UserTool added = acme.ownToolService().create(NewUserTool.of("deploy"));
            assertThat(acme.ownToolService().getUserTools()).extracting(UserTool::id).contains(added.id());
            assertThat(runtime.userToolService().getUserTools(ANNA)).extracting(UserTool::id).contains(added.id());
        }
    }

    @Test
    void a_view_opens_finds_and_lists_the_sessions_of_its_user_in_its_namespace() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));

            ManagedSessionHandle byName = acme.openSession("assistant");
            ManagedSessionHandle bySpec = acme.openSession(SessionSpec.of(ANNA, ASSISTANT));

            assertThat(byName.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(byName.getSession().userId()).isEqualTo(ANNA);
            assertThat(bySpec.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(byName.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(acme.sessionManagement().getSessions(ANNA)).extracting(ManagedSession::id)
                    .containsExactlyInAnyOrder(byName.sessionId(), bySpec.sessionId());
            assertThat(acme.openExistingSession(byName.sessionId())).get()
                    .extracting(ManagedSessionHandle::scope).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(runtime.in(Scope.local()).openExistingSession(byName.sessionId())).as("not in local").isEmpty();
            assertThatThrownBy(() -> acme.openSession("nobody")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void the_systems_view_opens_no_session_by_agent_name_and_hears_nothing() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement system = runtime.in(Scope.system(ACME));
            system.agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThatThrownBy(() -> system.openSession("assistant")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> system.listen(new Ended())).isInstanceOf(IllegalStateException.class);
            assertThat(system.openSession(SessionSpec.of(ANNA, ASSISTANT)).scope()).isEqualTo(Scope.system(ACME));
        }
    }

    @Test
    void a_view_with_a_user_finds_its_own_sessions_alone_one_without_a_user_finds_every_one() {
        // Not runtime(): anna would manage acme, and oversee it as well.
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            UserId ben = UserId.of("ben");
            ScopedManagement annas = runtime.in(Scope.of(ACME, ANNA));
            ScopedManagement bens = runtime.in(Scope.of(ACME, ben));
            ScopedManagement namespace = runtime.in(Scope.system(ACME));
            namespace.agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId annasSession = annas.openSession("assistant").sessionId();
            SessionId bensSession = bens.openSession("assistant").sessionId();

            assertThat(annas.openExistingSession(annasSession)).as("her own").isPresent();
            assertThat(annas.openExistingSession(bensSession)).as("ben's, as if there were none").isEmpty();
            assertThat(bens.openExistingSession(annasSession)).as("anna's, as if there were none").isEmpty();
            assertThat(namespace.openExistingSession(annasSession)).as("without a user").isPresent();
            assertThat(namespace.openExistingSession(bensSession)).as("without a user").isPresent();
            PluginManagementRuntime held = (PluginManagementRuntime) runtime;
            assertThatThrownBy(() -> held.handOut(Scope.of(ACME, ANNA), bensSession))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void a_views_listener_hears_the_sessions_of_its_user_in_its_namespace() throws InterruptedException {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = acme.listen(ended);

            ManagedSessionHandle annas = acme.openSession("assistant");
            ManagedSessionHandle inLocal = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));
            annas.ask("Hello?", APPROVE);
            inLocal.ask("Hello?", APPROVE);

            await(() -> !ended.turns.isEmpty());
            Thread.sleep(200);      // what else might come, of the session in local
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(annas.sessionId());
            subscription.close();
        }
    }

    @Test
    void the_handles_a_view_opens_close_with_the_runtime() {
        ManagementRuntime runtime = runtime();
        PluginManagementRuntime held = (PluginManagementRuntime) runtime;
        ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
        acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
        ManagedSessionHandle opened = acme.openSession("assistant");
        ManagedSessionHandle found = acme.openExistingSession(opened.sessionId()).orElseThrow();
        found.listen(new Ended());
        assertThat(held.holds(opened)).as("it holds nothing to let go of").isFalse();
        assertThat(held.holds(found)).isTrue();

        runtime.close();

        assertThat(List.of(opened, found)).noneMatch(held::holds);
        assertThatThrownBy(opened::getMessages).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(found::getMessages).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void the_current_view_follows_the_scope_of_the_calling_thread() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement current = runtime.current();
            runtime.in(Scope.of(ACME, ANNA)).agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThat(current.scope()).as("outside runIn").isEqualTo(Scope.local());
            assertThat(current.agentManagement().findAgentByName("assistant")).as("not in local").isEmpty();
            runtime.runIn(Scope.of(ACME, ANNA), () -> {
                assertThat(current.scope()).isEqualTo(Scope.of(ACME, ANNA));
                assertThat(current.agentManagement().findAgentByName("assistant")).isPresent();
                SessionId id = current.openSession("assistant").sessionId();
                assertThat(current.sessionManagement().findSession(id)).isPresent();
                assertThat(current.openExistingSession(id)).get()
                        .extracting(ManagedSessionHandle::scope).isEqualTo(Scope.of(ACME, ANNA));
            });
            assertThat(current.scope()).as("outside runIn again").isEqualTo(Scope.local());
            assertThat(current.openSession(SessionSpec.of(ANNA, ASSISTANT)).scope()).isEqualTo(Scope.local());
        }
    }

    @Test
    void a_handle_the_current_view_opens_keeps_the_scope_it_was_opened_in() throws Exception {
        try (ManagementRuntime runtime = runtime()) {
            runtime.in(Scope.of(ACME, ANNA)).agentManagement().create(ManagedAgent.of(ASSISTANT));

            ManagedSessionHandle opened = runtime.runIn(Scope.of(ACME, ANNA),
                    () -> runtime.current().openSession("assistant"));

            assertThat(opened.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(CompletableFuture.supplyAsync(() -> opened.ask("Hello?", APPROVE)).get()).isEqualTo("Answered.");
            assertThat(opened.rename("Kept in acme").title()).contains("Kept in acme");
            assertThat(runtime.in(Scope.of(ACME, ANNA)).sessionManagement().findSession(opened.sessionId())
                    .orElseThrow().title()).contains("Kept in acme");
            assertThat(runtime.current().openExistingSession(opened.sessionId())).as("not in local").isEmpty();
        }
    }

    @Test
    void the_current_view_listens_in_the_scope_of_the_calling_thread() throws InterruptedException {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = runtime.runIn(Scope.of(ACME, ANNA), () -> runtime.current().listen(ended));

            ManagedSessionHandle annas = acme.openSession("assistant");
            ManagedSessionHandle inLocal = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));
            annas.ask("Hello?", APPROVE);
            inLocal.ask("Hello?", APPROVE);

            await(() -> !ended.turns.isEmpty());
            Thread.sleep(200);      // what else might come, of the session in local
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(annas.sessionId());
            subscription.close();
            assertThatThrownBy(() -> runtime.current().listen(new Ended())).as("local has no user")
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void the_current_view_of_a_runtime_fixed_to_one_scope_is_that_scope() {
        try (ManagementRuntime runtime = withAcme(new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .scope(ScopeSupplier.withHome(Scope.of(ACME, ANNA)))
                .without(SessionTitleGeneratorPlugin.class).build())) {
            runtime.current().agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThat(runtime.current().scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(runtime.current().openSession("assistant").scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(runtime.in(Scope.of(ACME, ANNA)).agentManagement().findAgentByName("assistant")).isPresent();
        }
    }

    @Test
    void a_runtime_fixed_to_one_namespace_works_there_for_any_user() throws InterruptedException {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .scope(ScopeSupplier.withHome(Scope.local()))
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Scope annas = Scope.local().withUser(ANNA);
            ScopedManagement anna = runtime.in(annas);
            anna.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = anna.listen(ended);

            ManagedSessionHandle opened = anna.openSession("assistant");
            opened.ask("Hello?", APPROVE);

            assertThat(opened.getSession().userId()).isEqualTo(ANNA);
            await(() -> !ended.turns.isEmpty());
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(opened.sessionId());
            ScopeSupplier scope = runtime.get(ScopeSupplier.class);
            assertThat(runtime.runIn(annas, scope::get)).as("the user reaches what reads the scope").isEqualTo(annas);
            assertThat(scope.get()).as("outside runIn").isEqualTo(Scope.local());
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME, ANNA))).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> runtime.runIn(Scope.system(ACME), () -> { }))
                    .isInstanceOf(IllegalStateException.class);
            subscription.close();
        }
    }

    @Test
    void a_session_opened_by_spec_in_a_scope_with_a_user_is_that_users() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));

            assertThat(acme.openSession(SessionSpec.of(ASSISTANT)).getSession().userId())
                    .as("the local user becomes the scope's").isEqualTo(ANNA);
            assertThat(acme.openSession(SessionSpec.of(ANNA, ASSISTANT)).getSession().userId()).isEqualTo(ANNA);
            assertThatThrownBy(() -> acme.openSession(SessionSpec.of(UserId.of("bob"), ASSISTANT)))
                    .isInstanceOf(ai.mindconnect.agent.access.domain.AccessDeniedException.class);
        }
    }

    @Test
    void a_session_opened_by_spec_is_opened_through_the_session_management() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));

            ManagedSessionHandle opened = acme.openSession(SessionSpec.of(ASSISTANT));

            assertThat(opened.getSession().metadata())
                    .as("the default type and the mark of the agent the management gives a session")
                    .containsEntry(ManagedSession.TYPE, ManagedSession.CHAT)
                    .containsKey(ManagedSession.AGENT_DIGEST);
        }
    }

    @Test
    void a_fork_is_not_opened_by_spec_but_through_the_handle() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            ManagedSessionHandle original = acme.openSession(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> acme.openSession(SessionSpec.forkOf(original.getSession())))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("fork()");
            assertThat(original.fork().sessionId()).isNotEqualTo(original.sessionId());
        }
    }

    @Test
    void the_own_tools_of_a_view_are_its_users_and_a_view_without_a_user_has_none() {
        try (ManagementRuntime runtime = runtime()) {
            UserTool added = runtime.in(Scope.of(ACME, ANNA)).ownToolService().create(NewUserTool.of("deploy"));

            assertThat(runtime.userToolService().findUserTool(ANNA, added.id())).isPresent();
            assertThat(runtime.in(Scope.of(ACME, UserId.of("bob"))).ownToolService().getUserTools()).isEmpty();
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME)).ownToolService().getUserTools())
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    /** The turns a listener was told had ended. */
    private static final class Ended implements SessionListener {

        final List<Turn> turns = new CopyOnWriteArrayList<>();

        @Override
        public void event(TurnEvent event) {
        }

        @Override
        public void session(SessionLifecycleEvent event) {
        }

        @Override
        public void ended(Turn turn) {
            turns.add(turn);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
