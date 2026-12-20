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
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.port.in.DefaultManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;

/**
 * The runtime {@code runtime.in(scope)} hands out acts for its scope on whatever thread calls it, whoever is
 * bound there: its services, what it gets by type, the sessions it opens and finds, and its listener. The
 * local runtime does all that for whoever is bound on the calling thread.
 */
@Timeout(30)
class ScopedManagementRuntimeTest {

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

    private LocalManagementRuntime runtime() {
        return withAcme(new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build());
    }

    /** The runtime with the namespace acme, which anna manages: she shapes its agents. */
    private static LocalManagementRuntime withAcme(LocalManagementRuntime runtime) {
        if (runtime.namespaceService().findNamespace(ACME).isEmpty()) {
            runtime.namespaceService().create(ACME.value(), "Acme", ANNA);
        }
        return runtime;
    }

    @Test
    void the_services_of_a_view_work_in_its_namespace_from_a_plain_thread() throws Exception {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));

            CompletableFuture.runAsync(() -> acme.agentManagement().create(ManagedAgent.of(ASSISTANT))).get();

            assertThat(acme.agentManagement().findAgentByName("assistant")).isPresent();
            assertThat(runtime.in(Scope.local()).agentManagement().findAgentByName("assistant")).as("not in local").isEmpty();
            SessionId id = acme.openSession(StoredAgents.named(acme, "assistant")).sessionId();
            assertThat(acme.sessionManagement().findSession(id)).isPresent();
            assertThat(runtime.in(Scope.local()).sessionManagement().findSession(id)).as("not in local").isEmpty();
            UserTool added = acme.ownToolService().create(NewUserTool.of("deploy"));
            assertThat(acme.ownToolService().getUserTools()).extracting(UserTool::id).contains(added.id());
            assertThat(runtime.userToolService().getUserTools(ANNA)).extracting(UserTool::id).contains(added.id());
        }
    }

    @Test
    void a_view_says_it_acts_for_its_scope_on_any_thread_the_local_runtime_for_whoever_is_bound() throws Exception {
        try (LocalManagementRuntime runtime = runtime()) {
            Scope anna = Scope.of(ACME, ANNA);
            ManagementRuntime acme = runtime.in(anna);

            assertThat(acme.scope()).isEqualTo(anna);
            assertThat(CompletableFuture.supplyAsync(acme::scope).get()).as("on a plain thread").isEqualTo(anna);
            assertThat(runtime.scopeSupplier().callIn(Scope.system(ACME), acme::scope)).as("someone else bound")
                    .isEqualTo(anna);

            assertThat(runtime.scope()).as("nobody bound: the home scope").isEqualTo(Scope.local());
            assertThat(runtime.scopeSupplier().callIn(anna, runtime::scope)).isEqualTo(anna);
            assertThat(runtime.scopeSupplier().callIn(Scope.system(ACME), runtime::scope))
                    .isEqualTo(Scope.system(ACME));
        }
    }

    @Test
    void a_view_opens_finds_and_lists_the_sessions_of_its_user_in_its_namespace() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));

            ManagedSessionHandle byName = acme.openSession(StoredAgents.named(acme, "assistant"));
            ManagedSessionHandle bySpec = acme.openSession(SessionSpec.of(ANNA, ASSISTANT));

            assertThat(byName.getSession().userId()).isEqualTo(ANNA);
            assertThat(bySpec.getSession().userId()).isEqualTo(ANNA);
            assertThat(byName.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(acme.sessionManagement().getSessions(ANNA)).extracting(ManagedSession::id)
                    .containsExactlyInAnyOrder(byName.sessionId(), bySpec.sessionId());
            assertThat(acme.openExistingSession(byName.sessionId())).get()
                    .extracting(ManagedSessionHandle::sessionId).isEqualTo(byName.sessionId());
            assertThat(runtime.in(Scope.local()).openExistingSession(byName.sessionId())).as("not in local").isEmpty();
            assertThatThrownBy(() -> acme.openSession(StoredAgents.named(acme, "nobody"))).isInstanceOf(NotFoundException.class);
        }
    }

    @Test
    void the_systems_view_opens_no_session_by_agent_name_and_hears_nothing() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime system = runtime.in(Scope.system(ACME));
            system.agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThatThrownBy(() -> system.openSession(StoredAgents.named(system, "assistant"))).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> system.listen(new Ended())).isInstanceOf(IllegalStateException.class);
            assertThat(system.openSession(SessionSpec.of(ANNA, ASSISTANT)).getSession().userId()).isEqualTo(ANNA);
        }
    }

    @Test
    void a_view_with_a_user_finds_its_own_sessions_alone_one_without_a_user_finds_every_one() {
        // Not runtime(): anna would manage acme, and oversee it as well.
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            UserId ben = UserId.of("ben");
            ManagementRuntime annas = runtime.in(Scope.of(ACME, ANNA));
            ManagementRuntime bens = runtime.in(Scope.of(ACME, ben));
            ManagementRuntime namespace = runtime.in(Scope.system(ACME));
            namespace.agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId annasSession = annas.openSession(StoredAgents.named(annas, "assistant")).sessionId();
            SessionId bensSession = bens.openSession(StoredAgents.named(bens, "assistant")).sessionId();

            assertThat(annas.openExistingSession(annasSession)).as("her own").isPresent();
            assertThat(annas.openExistingSession(bensSession)).as("ben's, as if there were none").isEmpty();
            assertThat(bens.openExistingSession(annasSession)).as("anna's, as if there were none").isEmpty();
            assertThat(namespace.openExistingSession(annasSession)).as("without a user").isPresent();
            assertThat(namespace.openExistingSession(bensSession)).as("without a user").isPresent();
        }
    }

    @Test
    void a_views_listener_hears_the_sessions_of_its_user_in_its_namespace() throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = acme.listen(ended);

            ManagedSessionHandle annas = acme.openSession(StoredAgents.named(acme, "assistant"));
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
        LocalManagementRuntime runtime = runtime();
        ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
        acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
        ManagedSessionHandle opened = acme.openSession(StoredAgents.named(acme, "assistant"));
        ManagedSessionHandle found = acme.openExistingSession(opened.sessionId()).orElseThrow();
        found.listen(new Ended());

        runtime.close();

        assertThatThrownBy(opened::getMessages).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(found::getMessages).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(acme::sessionManagement).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void the_local_runtime_acts_for_whoever_is_bound_on_the_calling_thread() {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.in(Scope.of(ACME, ANNA)).agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThat(runtime.scopeSupplier().get()).as("nobody bound: the home scope").isEqualTo(Scope.local());
            assertThat(runtime.agentManagement().findAgentByName("assistant")).as("not in local").isEmpty();
            runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> {
                assertThat(runtime.get(ScopeSupplier.class).get()).isEqualTo(Scope.of(ACME, ANNA));
                assertThat(runtime.agentManagement().findAgentByName("assistant")).isPresent();
                SessionId id = runtime.openSession(StoredAgents.named(runtime, "assistant")).sessionId();
                assertThat(runtime.sessionManagement().findSession(id)).isPresent();
                assertThat(runtime.openExistingSession(id)).isPresent();
            });
            ManagedSessionHandle inLocal = runtime.openSession(SessionSpec.of(ANNA, ASSISTANT));
            assertThat(runtime.in(Scope.of(ACME, ANNA)).openExistingSession(inLocal.sessionId())).as("not in acme").isEmpty();
        }
    }

    @Test
    void a_handle_the_local_runtime_opens_keeps_acting_for_whoever_was_bound() throws Exception {
        try (LocalManagementRuntime runtime = runtime()) {
            runtime.in(Scope.of(ACME, ANNA)).agentManagement().create(ManagedAgent.of(ASSISTANT));

            ManagedSessionHandle opened = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA),
                    () -> runtime.openSession(StoredAgents.named(runtime, "assistant")));

            assertThat(CompletableFuture.supplyAsync(() -> opened.ask("Hello?", APPROVE)).get()).isEqualTo("Answered.");
            assertThat(runtime.scopeSupplier().runIn(Scope.of(ACME, UserId.of("ben")), () -> opened.getMessages()))
                    .as("ben bound, the handle still acts for anna").isNotEmpty();
            assertThat(opened.rename("Kept in acme").title()).contains("Kept in acme");
            assertThat(runtime.in(Scope.of(ACME, ANNA)).sessionManagement().findSession(opened.sessionId())
                    .orElseThrow().title()).contains("Kept in acme");
            assertThat(runtime.openExistingSession(opened.sessionId())).as("not in local").isEmpty();
        }
    }

    @Test
    void the_local_runtime_listens_for_whoever_is_bound() throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = runtime.scopeSupplier().runIn(Scope.of(ACME, ANNA), () -> runtime.listen(ended));

            ManagedSessionHandle annas = acme.openSession(StoredAgents.named(acme, "assistant"));
            ManagedSessionHandle inLocal = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));
            annas.ask("Hello?", APPROVE);
            inLocal.ask("Hello?", APPROVE);

            await(() -> !ended.turns.isEmpty());
            Thread.sleep(200);      // what else might come, of the session in local
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(annas.sessionId());
            subscription.close();
            assertThatThrownBy(() -> runtime.listen(new Ended())).as("local has no user")
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void a_runtime_fixed_to_one_scope_acts_for_it() {
        try (LocalManagementRuntime runtime = withAcme(new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .scope(ScopeSupplier.withHome(Scope.of(ACME, ANNA)))
                .without(SessionTitleGeneratorPlugin.class).build())) {
            runtime.agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThat(runtime.scopeSupplier().get()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(runtime.openSession(StoredAgents.named(runtime, "assistant")).getSession().userId()).isEqualTo(ANNA);
            assertThat(runtime.in(Scope.of(ACME, ANNA)).agentManagement().findAgentByName("assistant")).isPresent();
        }
    }

    @Test
    void a_runtime_fixed_to_one_namespace_works_there_for_any_user() throws InterruptedException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .scope(ScopeSupplier.withHome(Scope.local()))
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Scope annas = Scope.local().withUser(ANNA);
            ManagementRuntime anna = runtime.in(annas);
            anna.agentManagement().create(ManagedAgent.of(ASSISTANT));
            Ended ended = new Ended();
            Subscription subscription = anna.listen(ended);

            ManagedSessionHandle opened = anna.openSession(StoredAgents.named(anna, "assistant"));
            opened.ask("Hello?", APPROVE);

            assertThat(opened.getSession().userId()).isEqualTo(ANNA);
            await(() -> !ended.turns.isEmpty());
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(opened.sessionId());
            ScopeSupplier scope = runtime.get(ScopeSupplier.class);
            assertThat(runtime.scopeSupplier().runIn(annas, scope::get)).as("the user reaches what reads the scope").isEqualTo(annas);
            assertThat(scope.get()).as("outside runIn").isEqualTo(Scope.local());
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME, ANNA))).isInstanceOf(IllegalStateException.class);
            subscription.close();
        }
    }

    @Test
    void a_session_opened_by_spec_in_a_scope_with_a_user_is_that_users() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));

            assertThat(acme.openSession(SessionSpec.of(ASSISTANT)).getSession().userId())
                    .as("the local user becomes the scope's").isEqualTo(ANNA);
            assertThat(acme.openSession(SessionSpec.of(ANNA, ASSISTANT)).getSession().userId()).isEqualTo(ANNA);
            assertThatThrownBy(() -> acme.openSession(SessionSpec.of(UserId.of("bob"), ASSISTANT)))
                    .isInstanceOf(ai.mindconnect.agent.access.domain.AccessDeniedException.class);
        }
    }

    @Test
    void a_session_opened_by_spec_is_opened_through_the_session_management() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));

            ManagedSessionHandle opened = acme.openSession(SessionSpec.of(ASSISTANT));

            assertThat(opened.getSession().metadata())
                    .as("the default type and the mark of the agent the management gives a session")
                    .containsEntry(ManagedSession.TYPE, ManagedSession.CHAT)
                    .containsKey(ManagedSession.AGENT_DIGEST);
        }
    }

    @Test
    void a_fork_is_not_opened_by_spec_but_through_the_handle() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            ManagedSessionHandle original = acme.openSession(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> acme.openSession(SessionSpec.forkOf(original.getSession())))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("fork()");
            assertThat(original.fork().sessionId()).isNotEqualTo(original.sessionId());
        }
    }

    @Test
    void the_own_tools_of_a_view_are_its_users_and_a_view_without_a_user_has_none() {
        try (LocalManagementRuntime runtime = runtime()) {
            UserTool added = runtime.in(Scope.of(ACME, ANNA)).ownToolService().create(NewUserTool.of("deploy"));

            assertThat(runtime.userToolService().findUserTool(ANNA, added.id())).isPresent();
            assertThat(runtime.in(Scope.of(ACME, UserId.of("bob"))).ownToolService().getUserTools()).isEmpty();
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME)).ownToolService().getUserTools())
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void a_scoped_runtime_acts_for_its_scope_whoever_is_bound_and_on_an_unbound_thread() throws Exception {
        try (LocalManagementRuntime runtime = runtime()) {
            UserId ben = UserId.of("ben");
            ManagementRuntime annas = runtime.in(Scope.of(ACME, ANNA));
            annas.agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId hers = annas.openSession(StoredAgents.named(annas, "assistant")).sessionId();

            List<ManagedSession> whileBenIsBound = runtime.scopeSupplier().runIn(Scope.of(ACME, ben),
                    () -> annas.sessionManagement().getSessions(ANNA));
            List<ManagedSession> onAPlainThread = CompletableFuture.supplyAsync(
                    () -> annas.sessionManagement().getSessions(ANNA)).get();

            assertThat(whileBenIsBound).extracting(ManagedSession::id).containsExactly(hers);
            assertThat(onAPlainThread).extracting(ManagedSession::id).containsExactly(hers);
            assertThat(runtime.scopeSupplier().runIn(Scope.of(ACME, ben),
                    () -> runtime.sessionManagement().getSessions(ANNA))).as("ben himself").isEmpty();
        }
    }

    @Test
    void what_a_scoped_runtime_gets_by_type_acts_for_its_scope_and_a_class_is_refused() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime annas = runtime.in(Scope.of(ACME, ANNA));

            ScopeSupplier seen = runtime.scopeSupplier().runIn(Scope.of(ACME, UserId.of("ben")),
                    () -> annas.get(ScopeSupplier.class));

            assertThat(seen.get()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(annas.find(ScopeSupplier.class)).get().extracting(ScopeSupplier::get).isEqualTo(Scope.of(ACME, ANNA));
            assertThatThrownBy(() -> annas.get(WorkingDirBrowser.class)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("interfaces");
            assertThatThrownBy(() -> annas.find(WorkingDirBrowser.class)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void a_handle_over_a_scoped_runtime_is_refused_by_the_services_where_its_scope_may_not_write() {
        try (LocalManagementRuntime runtime = runtime()) {
            UserId ben = UserId.of("ben");
            runtime.in(Scope.of(ACME, ANNA)).agentManagement().create(ManagedAgent.of(ASSISTANT));
            SessionId bens = runtime.in(Scope.of(ACME, ben)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ben)), "assistant")).sessionId();
            // anna manages acme: she reads ben's session, but may not change it.
            ManagedSessionHandle annas = runtime.in(Scope.of(ACME, ANNA)).openExistingSession(bens).orElseThrow();

            assertThat(annas.getMessages()).isEmpty();
            assertThatThrownBy(() -> annas.submit(SessionTurnRequest.text("Hello?"), TurnListener.NOBODY))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> annas.rename("Hers now")).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(annas::compress).isInstanceOf(AccessDeniedException.class);
            ManagedSessionHandle direct = new DefaultManagedSessionHandle(runtime.in(Scope.of(ACME, ANNA)), bens);
            assertThatThrownBy(() -> direct.rename("Hers now")).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void closing_a_handle_ends_the_listeners_put_through_it() throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));
            ManagedSessionHandle handle = acme.openSession(StoredAgents.named(acme, "assistant"));
            Ended onSession = new Ended();
            List<Turn> onTurn = new CopyOnWriteArrayList<>();
            handle.listen(onSession);
            handle.ask("Hello?", APPROVE);
            await(() -> onSession.turns.size() == 1);
            TurnHandle running = handle.submit(SessionTurnRequest.text("Again?"), TurnListener.NOBODY);
            running.listen(new TurnListener() {
                @Override
                public void onEvent(TurnEvent event) {
                }

                @Override
                public void onEnded(Turn turn) {
                    onTurn.add(turn);
                }
            });
            running.awaitStandstill();
            await(() -> onSession.turns.size() == 2);

            handle.close();
            acme.openExistingSession(handle.sessionId()).orElseThrow().ask("Once more?", APPROVE);
            Thread.sleep(200);      // what a listener still in place would hear

            assertThat(onSession.turns).hasSize(2);
            assertThat(onTurn).as("let go of when its turn ended").hasSize(1);
            assertThatThrownBy(() -> handle.listen(new Ended())).isInstanceOf(IllegalStateException.class);
        }
    }

    /** The turns a listener was told had ended. */
    private static final class Ended implements SessionListener {

        final List<Turn> turns = new CopyOnWriteArrayList<>();

        @Override
        public void onEvent(TurnEvent event) {
        }

        @Override
        public void onEvent(SessionLifecycleEvent event) {
        }

        @Override
        public void onEnded(Turn turn) {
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
