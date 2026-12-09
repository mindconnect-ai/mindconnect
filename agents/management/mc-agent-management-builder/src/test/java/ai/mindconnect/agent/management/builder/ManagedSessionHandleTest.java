package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * The session handle of a management runtime keeps the namespace and the user it was opened in:
 * everything done through it works there, without {@code runIn}, and the runtime lets go of it when
 * it closes. A user's listener hears every session of that user in the namespace.
 */
@Timeout(30)
class ManagedSessionHandleTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final AgentDefinition REVIEWER = AgentDefinition.of("reviewer", "any")
            .withDescription("Reviews.")
            .withInstructions("You review.");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BOB = UserId.of("bob");
    private static final Namespace ACME = new Namespace("acme");
    private static final Function<Interruption, InterruptionAnswer> APPROVE =
            interruption -> InterruptionAnswer.approve(interruption.id());

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");

    private ManagementRuntime runtime() {
        ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build();
        runtime.runIn(Scope.of(ACME), () -> {
            runtime.agentManagement().create(ManagedAgent.of(ASSISTANT));
            runtime.agentManagement().create(ManagedAgent.of(REVIEWER));
        });
        return runtime;
    }

    @Test
    void a_handle_opened_in_a_scope_works_in_it_outside_run_in() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.runIn(Scope.of(ACME, ANNA),
                    () -> runtime.openSession(SessionSpec.of(ANNA, ASSISTANT)));

            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            Turn turn = handle.run(SessionTurnRequest.text("Again?"));

            assertThat(turn.answered().text()).isEqualTo("Answered.");
            assertThat(handle.getMessages()).hasSize(4);
            assertThat(handle.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            // Outside runIn the runtime works in local, where the session is not.
            assertThat(runtime.sessionService().findSession(handle.getSessionId())).isEmpty();
            assertThat(runtime.runIn(Scope.of(ACME), () -> runtime.sessionService().findSession(handle.getSessionId())))
                    .isPresent();
        }
    }

    @Test
    void a_handle_asks_steers_and_waits_in_its_scope_outside_run_in() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.runIn(Scope.of(ACME), () -> runtime.openSession(ANNA, "assistant"));

            assertThat(handle.ask("Hello?")).isEqualTo("Answered.");
            assertThat(handle.steer("Anyone there?")).isEmpty();
            assertThat(handle.awaitIdle(Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
            assertThat(handle.getMessages()).hasSize(2);
        }
    }

    @Test
    void a_session_on_a_stored_agent_is_opened_by_its_name_for_a_user_in_the_namespace_of_the_caller() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.runIn(Scope.of(ACME),
                    () -> runtime.openSession(ANNA, "assistant"));

            assertThat(handle.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(handle.getSession().userId()).isEqualTo(ANNA);
            assertThat(handle.getSession().agent().name()).isEqualTo("assistant");
            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThatThrownBy(() -> runtime.runIn(Scope.of(ACME), () -> runtime.openSession(ANNA, "nobody")))
                    .isInstanceOf(IllegalArgumentException.class);
            // In local there is no stored agent of that name.
            assertThatThrownBy(() -> runtime.openSession(ANNA, "assistant"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void a_handle_forks_renames_switches_agent_attaches_and_deletes_in_its_scope() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.runIn(Scope.of(ACME), () -> runtime.openSession(ANNA, "assistant"));
            handle.ask("Hello?", APPROVE);

            ManagedSessionHandle copy = handle.fork();
            ManagedSession renamed = copy.rename("The copy");
            ManagedSession switched = copy.useAgent("reviewer");
            ManagedSession attached = copy.attachFile(new SessionAttachment(Optional.empty(), "notes.txt",
                    Optional.of("text/plain"), 5, Optional.empty()));

            assertThat(copy.getScope()).isEqualTo(handle.getScope());
            assertThat(copy.getSessionId()).isNotEqualTo(handle.getSessionId());
            assertThat(copy.getMessages()).hasSameSizeAs(handle.getMessages());
            assertThat(renamed.title()).contains("The copy");
            assertThat(switched.agent().orElseThrow().definition().name()).isEqualTo("reviewer");
            assertThat(attached.attachments()).extracting(SessionAttachment::name).containsExactly("notes.txt");
            assertThatThrownBy(() -> copy.useAgent("nobody")).isInstanceOf(IllegalArgumentException.class);

            PluginManagementRuntime held = (PluginManagementRuntime) runtime;
            assertThat(held.holds(copy)).isTrue();
            SessionId gone = copy.getSessionId();
            copy.delete();

            assertThat(held.holds(copy)).isFalse();
            assertThat(runtime.runIn(Scope.of(ACME), () -> runtime.sessionManagement().findSession(gone))).isEmpty();
            assertThat(handle.getMessages()).isNotEmpty();
        }
    }

    @Test
    void a_session_found_in_a_scope_comes_as_a_handle_that_works_in_it_outside_run_in() {
        try (ManagementRuntime runtime = runtime()) {
            SessionId id = runtime.runIn(Scope.of(ACME, ANNA), () -> runtime.openSession(ANNA, "assistant").getSessionId());

            ManagedSessionHandle found = runtime.runIn(Scope.of(ACME, ANNA), () -> runtime.findManagedSession(id)).orElseThrow();

            assertThat(found.getScope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(found.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(found.getMessages()).isNotEmpty();
            assertThat(runtime.findManagedSession(id)).as("not a session of the local namespace").isEmpty();
            assertThat(runtime.runIn(Scope.of(ACME), () -> runtime.findSession(id))).get()
                    .isInstanceOf(ManagedSessionHandle.class);
            assertThat(runtime.runIn(Scope.of(ACME), () -> runtime.getSessions(ANNA))).extracting(session -> session.id())
                    .containsExactly(id);
        }
    }

    @Test
    void closing_the_runtime_closes_the_handles_it_opened() {
        ManagementRuntime runtime = runtime();
        PluginManagementRuntime held = (PluginManagementRuntime) runtime;
        ManagedSessionHandle opened = runtime.openSession(SessionSpec.of(ANNA, ASSISTANT));
        ManagedSessionHandle onStored = runtime.runIn(Scope.of(ACME), () -> runtime.openSession(ANNA, "assistant"));
        ManagedSessionHandle forked = onStored.fork();
        opened.listen(new Heard());

        runtime.close();

        assertThat(List.of(opened, onStored, forked)).noneMatch(held::holds);
    }

    @Test
    void a_users_listener_hears_a_session_opened_after_it_listened_and_nothing_of_another_users()
            throws InterruptedException {
        try (ManagementRuntime runtime = runtime()) {
            Heard heard = new Heard();
            Subscription subscription = runtime.runIn(Scope.of(ACME), () -> runtime.listen(ANNA, heard));
            ManagedSessionHandle annas = runtime.runIn(Scope.of(ACME), () -> runtime.openSession(ANNA, "assistant"));
            ManagedSessionHandle bobs = runtime.runIn(Scope.of(ACME), () -> runtime.openSession(BOB, "assistant"));
            ManagedSessionHandle annasInLocal = runtime.openSession(SessionSpec.of(ANNA, ASSISTANT));

            annas.ask("Hello?", APPROVE);
            bobs.ask("Hello?", APPROVE);
            annasInLocal.ask("Hello?", APPROVE);

            await(() -> heard.ended.stream().anyMatch(turn -> turn.sessionId().equals(annas.getSessionId()))
                    && heard.lifecycle.stream().anyMatch(event -> event instanceof SessionLifecycleEvent.Opened
                            && event.sessionId().equals(annas.getSessionId())));
            Thread.sleep(200);      // what else might come, of the other sessions
            assertThat(heard.events).extracting(TurnEvent::sessionId).containsOnly(annas.getSessionId());
            assertThat(heard.ended).extracting(Turn::sessionId).containsExactly(annas.getSessionId());
            assertThat(heard.lifecycle).extracting(SessionLifecycleEvent::sessionId)
                    .containsOnly(annas.getSessionId());

            subscription.close();
            annas.ask("Once more?", APPROVE);
            Thread.sleep(200);
            assertThat(heard.ended).hasSize(1);
        }
    }

    /** What a user's listener was told. */
    private static final class Heard implements SessionListener {

        final List<TurnEvent> events = new CopyOnWriteArrayList<>();
        final List<Turn> ended = new CopyOnWriteArrayList<>();
        final List<SessionLifecycleEvent> lifecycle = new CopyOnWriteArrayList<>();

        @Override
        public void event(TurnEvent event) {
            events.add(event);
        }

        @Override
        public void ended(Turn turn) {
            ended.add(turn);
        }

        @Override
        public void session(SessionLifecycleEvent event) {
            lifecycle.add(event);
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
