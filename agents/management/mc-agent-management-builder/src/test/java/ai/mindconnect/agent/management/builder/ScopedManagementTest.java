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
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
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
 * are the runtime's.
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
        return new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void the_services_of_a_view_work_in_its_namespace_from_a_plain_thread() throws Exception {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));

            CompletableFuture.runAsync(() -> acme.agentManagement().create(ManagedAgent.of(ASSISTANT))).get();

            assertThat(acme.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(acme.agentManagement().findByName("assistant")).isPresent();
            assertThat(runtime.agentManagement().findByName("assistant")).as("not in local").isEmpty();
            SessionId id = acme.openSession("assistant").getSessionId();
            assertThat(acme.sessionManagement().findSession(id)).isPresent();
            assertThat(runtime.sessionManagement().findSession(id)).as("not in local").isEmpty();
            UserTool added = acme.userToolService().add(ANNA, NewUserTool.of("deploy"));
            assertThat(acme.userToolService().getUserTools(ANNA)).extracting(UserTool::id).contains(added.id());
        }
    }

    @Test
    void a_view_opens_finds_and_lists_the_sessions_of_its_user_in_its_namespace() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            acme.agentManagement().create(ManagedAgent.of(ASSISTANT));

            ManagedSessionHandle byName = acme.openSession("assistant");
            ManagedSessionHandle bySpec = acme.openSession(SessionSpec.of(ANNA, ASSISTANT));

            assertThat(byName.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(byName.getSession().userId()).isEqualTo(ANNA);
            assertThat(bySpec.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(byName.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(acme.getSessions()).extracting(Session::id)
                    .containsExactlyInAnyOrder(byName.getSessionId(), bySpec.getSessionId());
            assertThat(acme.findManagedSession(byName.getSessionId())).get()
                    .extracting(ManagedSessionHandle::getScope).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(runtime.findManagedSession(byName.getSessionId())).as("not in local").isEmpty();
            assertThat(runtime.in(Scope.local()).findManagedSession(byName.getSessionId())).isEmpty();
            assertThatThrownBy(() -> acme.openSession("nobody")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void a_view_without_a_user_opens_no_session_by_agent_name_lists_and_hears_nothing() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement nobody = runtime.in(Scope.of(ACME));
            nobody.agentManagement().create(ManagedAgent.of(ASSISTANT));

            assertThatThrownBy(() -> nobody.openSession("assistant")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(nobody::getSessions).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> nobody.listen(new Ended())).isInstanceOf(IllegalStateException.class);
            assertThat(nobody.openSession(SessionSpec.of(ANNA, ASSISTANT)).getScope()).isEqualTo(Scope.of(ACME));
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
            ManagedSessionHandle inLocal = runtime.openSession(SessionSpec.of(ANNA, ASSISTANT));
            annas.ask("Hello?", APPROVE);
            inLocal.ask("Hello?", APPROVE);

            await(() -> !ended.turns.isEmpty());
            Thread.sleep(200);      // what else might come, of the session in local
            assertThat(ended.turns).extracting(Turn::sessionId).containsExactly(annas.getSessionId());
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
        ManagedSessionHandle found = acme.findManagedSession(opened.getSessionId()).orElseThrow();

        runtime.close();

        assertThat(List.of(opened, found)).noneMatch(held::holds);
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
