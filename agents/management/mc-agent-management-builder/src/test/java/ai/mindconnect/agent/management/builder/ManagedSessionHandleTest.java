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
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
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
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The session handle of a management runtime keeps the namespace and the user it was opened in:
 * everything done through it works there, on any thread, and the runtime lets go of it when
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
        AgentManagement agents = runtime.in(Scope.system(ACME)).agentManagement();
        agents.create(ManagedAgent.of(ASSISTANT));
        agents.create(ManagedAgent.of(REVIEWER));
        return runtime;
    }

    @Test
    void a_handle_opened_in_a_scope_works_in_it_on_any_thread() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(SessionSpec.of(ANNA, ASSISTANT));

            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            Turn turn = handle.run(SessionTurnRequest.text("Again?"));

            assertThat(turn.answered().text()).isEqualTo("Answered.");
            assertThat(handle.getMessages()).hasSize(4);
            assertThat(handle.scope()).isEqualTo(Scope.of(ACME, ANNA));
            // The session is acme's, not local's.
            assertThat(runtime.in(Scope.local()).openExistingSession(handle.sessionId())).isEmpty();
            assertThat(runtime.in(Scope.system(ACME)).openExistingSession(handle.sessionId())).isPresent();
        }
    }

    @Test
    void a_handle_asks_steers_and_waits_in_its_scope() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");

            assertThat(handle.ask("Hello?")).isEqualTo("Answered.");
            assertThat(handle.steer("Anyone there?")).isEmpty();
            assertThat(handle.awaitIdle(Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
            assertThat(handle.getMessages()).hasSize(2);
        }
    }

    @Test
    void a_session_on_a_stored_agent_is_opened_by_its_name_for_the_user_in_the_namespace_of_the_view() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");

            assertThat(handle.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(handle.getSession().userId()).isEqualTo(ANNA);
            assertThat(handle.getSession().agent().name()).isEqualTo("assistant");
            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME, ANNA)).openSession("nobody"))
                    .isInstanceOf(IllegalArgumentException.class);
            // In local there is no stored agent of that name.
            assertThatThrownBy(() -> runtime.in(Scope.local().withUser(ANNA)).openSession("assistant"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void a_handle_forks_renames_switches_agent_attaches_and_deletes_in_its_scope() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");
            handle.ask("Hello?", APPROVE);

            ManagedSessionHandle copy = handle.fork();
            ManagedSession renamed = copy.rename("The copy");
            ManagedSession switched = copy.useAgent("reviewer");
            ManagedSession attached = copy.attachFile(new SessionAttachment(Optional.empty(), "notes.txt",
                    Optional.of("text/plain"), 5, Optional.empty()));

            assertThat(copy.scope()).isEqualTo(handle.scope());
            assertThat(copy.sessionId()).isNotEqualTo(handle.sessionId());
            assertThat(copy.getMessages()).hasSameSizeAs(handle.getMessages());
            assertThat(renamed.title()).contains("The copy");
            assertThat(switched.agent().orElseThrow().definition().name()).isEqualTo("reviewer");
            assertThat(attached.attachments()).extracting(SessionAttachment::name).containsExactly("notes.txt");
            assertThatThrownBy(() -> copy.useAgent("nobody")).isInstanceOf(IllegalArgumentException.class);

            PluginManagementRuntime held = (PluginManagementRuntime) runtime;
            assertThat(held.holds(copy)).as("it holds nothing to let go of").isFalse();
            copy.listen(new Heard());
            assertThat(held.holds(copy)).isTrue();
            SessionId gone = copy.sessionId();
            copy.delete();

            assertThat(held.holds(copy)).isFalse();
            assertThat(runtime.in(Scope.system(ACME)).sessionManagement().findSession(gone)).isEmpty();
            assertThat(handle.getMessages()).isNotEmpty();
        }
    }

    @Test
    void a_session_found_in_a_scope_comes_as_a_handle_that_works_in_it() {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            SessionId id = acme.openSession("assistant").sessionId();

            ManagedSessionHandle found = acme.openExistingSession(id).orElseThrow();

            assertThat(found.scope()).isEqualTo(Scope.of(ACME, ANNA));
            assertThat(found.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(found.getMessages()).isNotEmpty();
            assertThat(runtime.in(Scope.local()).openExistingSession(id)).as("not a session of the local namespace").isEmpty();
            assertThat(acme.sessionManagement().getSessions(ANNA)).extracting(ManagedSession::id).containsExactly(id);
        }
    }

    @Test
    void closing_the_runtime_closes_the_handles_it_opened() {
        ManagementRuntime runtime = runtime();
        PluginManagementRuntime held = (PluginManagementRuntime) runtime;
        ManagedSessionHandle opened = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));
        ManagedSessionHandle onStored = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");
        ManagedSessionHandle forked = onStored.fork();
        opened.listen(new Heard());

        runtime.close();

        assertThat(List.of(opened, onStored, forked)).noneMatch(held::holds);
        for (ManagedSessionHandle handle : List.of(opened, onStored, forked)) {
            assertThatThrownBy(handle::getMessages).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::findUnfinishedTurn).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void a_handle_is_held_by_the_runtime_from_its_first_listener_on_a_turn_or_the_session() {
        try (ManagementRuntime runtime = runtime()) {
            PluginManagementRuntime held = (PluginManagementRuntime) runtime;
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");
            TurnHandle turn = handle.submit(SessionTurnRequest.text("Hello?"), TurnListener.NOBODY);
            turn.awaitStandstill();
            assertThat(held.holds(handle)).as("asked and submitted, nothing to let go of").isFalse();

            turn.listen(event -> { });

            assertThat(held.holds(handle)).isTrue();
            assertThat(handle.findTurn(turn.turnId()).orElseThrow().getTurn().text()).isEqualTo("Answered.");
        }
    }

    @Test
    void a_users_listener_hears_a_session_opened_after_it_listened_and_nothing_of_another_users()
            throws InterruptedException {
        try (ManagementRuntime runtime = runtime()) {
            Heard heard = new Heard();
            Subscription subscription = runtime.in(Scope.of(ACME, ANNA)).listen(heard);
            ManagedSessionHandle annas = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");
            ManagedSessionHandle bobs = runtime.in(Scope.of(ACME, BOB)).openSession("assistant");
            ManagedSessionHandle annasInLocal = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));

            annas.ask("Hello?", APPROVE);
            bobs.ask("Hello?", APPROVE);
            annasInLocal.ask("Hello?", APPROVE);

            await(() -> heard.ended.stream().anyMatch(turn -> turn.sessionId().equals(annas.sessionId()))
                    && heard.lifecycle.stream().anyMatch(event -> event instanceof SessionLifecycleEvent.Opened
                            && event.sessionId().equals(annas.sessionId())));
            Thread.sleep(200);      // what else might come, of the other sessions
            assertThat(heard.events).extracting(TurnEvent::sessionId).containsOnly(annas.sessionId());
            assertThat(heard.ended).extracting(Turn::sessionId).containsExactly(annas.sessionId());
            assertThat(heard.lifecycle).extracting(SessionLifecycleEvent::sessionId)
                    .containsOnly(annas.sessionId());

            subscription.close();
            annas.ask("Once more?", APPROVE);
            Thread.sleep(200);
            assertThat(heard.ended).hasSize(1);
        }
    }

    @Test
    void a_closed_handle_does_nothing_more_to_its_session() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");
            handle.close();

            assertThatThrownBy(() -> handle.ask("Hello?")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.listen(new Heard())).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::fork).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.rename("Too late")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.useAgent("reviewer")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::delete).isInstanceOf(IllegalStateException.class);
            handle.close();
            assertThat(handle.getSession().metadata()).as("not renamed").doesNotContainKey(ManagedSession.TITLE);
            assertThat(runtime.in(Scope.system(ACME)).openExistingSession(handle.sessionId())).as("not deleted").isPresent();
        }
    }

    @Test
    void a_handle_reads_its_session_as_it_stands_now() {
        try (ManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession("assistant");

            handle.rename("Renamed");
            handle.useAgent("reviewer");

            assertThat(handle.getSession().metadata()).containsEntry(ManagedSession.TITLE, "Renamed");
            assertThat(handle.getSession().agent().name()).isEqualTo("reviewer");
            SessionId id = handle.sessionId();
            handle.delete();
            assertThat(handle.sessionId()).isEqualTo(id);
            assertThatThrownBy(handle::getSession).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void a_closed_runtime_hands_out_no_handle_and_no_listener() {
        ManagementRuntime runtime = runtime();
        ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
        ManagedSessionHandle handle = acme.openSession("assistant");

        runtime.close();

        assertThatThrownBy(() -> acme.openSession("assistant")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> acme.openExistingSession(handle.sessionId())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> acme.listen(new Heard())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::fork).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_users_listener_hears_a_fork_opened_as_a_child_once_with_its_parent()
            throws InterruptedException {
        try (ManagementRuntime runtime = runtime()) {
            ScopedManagement acme = runtime.in(Scope.of(ACME, ANNA));
            ManagedSessionHandle parent = acme.openSession("assistant");
            parent.ask("Hello?", APPROVE);
            Heard heard = new Heard();
            Subscription subscription = acme.listen(heard);

            SessionId child = acme.sessionManagement().forkAsChild(parent.sessionId()).id();
            ManagedSessionHandle onChild = acme.openExistingSession(child).orElseThrow();
            onChild.ask("And you?", APPROVE);

            await(() -> heard.ended.stream().anyMatch(turn -> turn.sessionId().equals(child)));
            Thread.sleep(200);      // a second telling, if there were one
            assertThat(heard.ended).extracting(Turn::sessionId).containsExactly(child);
            assertThat(heard.lifecycle).extracting(SessionLifecycleEvent::sessionId).doesNotContain(child);
            subscription.close();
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
