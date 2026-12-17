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

import ai.mindconnect.agent.AgentId;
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
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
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
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.common.NotFoundException;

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

    private LocalManagementRuntime runtime() {
        LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build();
        AgentManagement agents = runtime.in(Scope.system(ACME)).agentManagement();
        agents.create(ManagedAgent.of(ASSISTANT));
        agents.create(ManagedAgent.of(REVIEWER));
        return runtime;
    }

    @Test
    void a_handle_opened_in_a_scope_works_in_it_on_any_thread() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(SessionSpec.of(ANNA, ASSISTANT));

            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            Turn turn = handle.run(SessionTurnRequest.text("Again?"));

            assertThat(turn.answered().text()).isEqualTo("Answered.");
            assertThat(handle.getMessages()).hasSize(4);
            // The session is acme's, not local's.
            assertThat(runtime.in(Scope.local()).openExistingSession(handle.sessionId())).isEmpty();
            assertThat(runtime.in(Scope.system(ACME)).openExistingSession(handle.sessionId())).isPresent();
        }
    }

    @Test
    void a_handle_asks_steers_and_waits_in_its_scope() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));

            assertThat(handle.ask("Hello?")).isEqualTo("Answered.");
            assertThat(handle.steer("Anyone there?")).isEmpty();
            assertThat(handle.awaitIdle(Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
            assertThat(handle.getMessages()).hasSize(2);
        }
    }

    @Test
    void a_session_on_a_stored_agent_is_opened_by_its_name_for_the_user_in_the_namespace_of_the_view() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));

            assertThat(handle.getSession().userId()).isEqualTo(ANNA);
            assertThat(handle.getSession().agent().name()).isEqualTo("assistant");
            assertThat(handle.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThatThrownBy(() -> runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "nobody")))
                    .isInstanceOf(NotFoundException.class);
            // In local there is no stored agent of that name.
            assertThatThrownBy(() -> runtime.in(Scope.local().withUser(ANNA)).openSession(StoredAgents.named(runtime.in(Scope.local().withUser(ANNA)), "assistant")))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Test
    void a_handle_forks_renames_switches_agent_attaches_and_deletes_in_its_scope() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));
            handle.ask("Hello?", APPROVE);

            ManagedSessionHandle copy = handle.fork();
            ManagedSession renamed = copy.rename("The copy");
            ManagedSession switched = copy.useAgent(reviewerOf(runtime));
            ManagedSession attached = copy.attachFile(new SessionAttachment(Optional.empty(), "notes.txt",
                    Optional.of("text/plain"), 5, Optional.empty(), false));

            assertThat(copy.getSession().userId()).isEqualTo(handle.getSession().userId());
            assertThat(copy.sessionId()).isNotEqualTo(handle.sessionId());
            assertThat(copy.getMessages()).hasSameSizeAs(handle.getMessages());
            assertThat(renamed.title()).contains("The copy");
            assertThat(switched.agent().orElseThrow().definition().name()).isEqualTo("reviewer");
            assertThat(attached.attachments()).extracting(SessionAttachment::name).containsExactly("notes.txt");
            assertThatThrownBy(() -> copy.useAgent(AgentId.of("nobody"))).isInstanceOf(IllegalArgumentException.class);

            copy.listen(new Heard());
            SessionId gone = copy.sessionId();
            copy.delete();

            assertThatThrownBy(() -> copy.listen(new Heard())).as("closed with the delete")
                    .isInstanceOf(IllegalStateException.class);
            assertThat(runtime.in(Scope.system(ACME)).sessionManagement().findSession(gone)).isEmpty();
            assertThat(handle.getMessages()).isNotEmpty();
        }
    }

    @Test
    void a_session_found_in_a_scope_comes_as_a_handle_that_works_in_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            SessionId id = acme.openSession(StoredAgents.named(acme, "assistant")).sessionId();

            ManagedSessionHandle found = acme.openExistingSession(id).orElseThrow();

            assertThat(found.ask("Hello?", APPROVE)).isEqualTo("Answered.");
            assertThat(found.getMessages()).isNotEmpty();
            assertThat(runtime.in(Scope.local()).openExistingSession(id)).as("not a session of the local namespace").isEmpty();
            assertThat(acme.sessionManagement().getSessions(ANNA)).extracting(ManagedSession::id).containsExactly(id);
        }
    }

    @Test
    void closing_the_runtime_closes_the_handles_it_opened() {
        LocalManagementRuntime runtime = runtime();
        ManagedSessionHandle opened = runtime.in(Scope.local()).openSession(SessionSpec.of(ANNA, ASSISTANT));
        ManagedSessionHandle onStored = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));
        ManagedSessionHandle forked = onStored.fork();
        opened.listen(new Heard());

        runtime.close();

        for (ManagedSessionHandle handle : List.of(opened, onStored, forked)) {
            assertThatThrownBy(handle::getMessages).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::findUnfinishedTurn).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void a_handle_finds_a_turn_it_submitted_and_listens_to_it() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));
            TurnHandle turn = handle.submit(SessionTurnRequest.text("Hello?"), TurnListener.NOBODY);
            turn.awaitStandstill();

            turn.listen(event -> { });

            assertThat(handle.findTurn(turn.turnId()).orElseThrow().getTurn().text()).isEqualTo("Answered.");
        }
    }

    @Test
    void a_users_listener_hears_a_session_opened_after_it_listened_and_nothing_of_another_users()
            throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            Heard heard = new Heard();
            Subscription subscription = runtime.in(Scope.of(ACME, ANNA)).listen(heard);
            ManagedSessionHandle annas = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));
            ManagedSessionHandle bobs = runtime.in(Scope.of(ACME, BOB)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, BOB)), "assistant"));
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
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));
            handle.close();

            assertThatThrownBy(() -> handle.ask("Hello?")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.listen(new Heard())).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::fork).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.rename("Too late")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> handle.useAgent(reviewerOf(runtime))).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(handle::delete).isInstanceOf(IllegalStateException.class);
            handle.close();
            assertThat(handle.getSession().metadata()).as("not renamed").doesNotContainKey(ManagedSession.TITLE);
            assertThat(runtime.in(Scope.system(ACME)).openExistingSession(handle.sessionId())).as("not deleted").isPresent();
        }
    }

    @Test
    void a_handle_reads_its_session_as_it_stands_now() {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagedSessionHandle handle = runtime.in(Scope.of(ACME, ANNA)).openSession(StoredAgents.named(runtime.in(Scope.of(ACME, ANNA)), "assistant"));

            handle.rename("Renamed");
            handle.useAgent(reviewerOf(runtime));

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
        LocalManagementRuntime runtime = runtime();
        ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
        ManagedSessionHandle handle = acme.openSession(StoredAgents.named(acme, "assistant"));

        runtime.close();

        assertThatThrownBy(() -> acme.openSession(StoredAgents.named(acme, "assistant"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> acme.openExistingSession(handle.sessionId())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> acme.listen(new Heard())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::fork).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_users_listener_hears_a_fork_opened_as_a_child_once_with_its_parent()
            throws InterruptedException {
        try (LocalManagementRuntime runtime = runtime()) {
            ManagementRuntime acme = runtime.in(Scope.of(ACME, ANNA));
            ManagedSessionHandle parent = acme.openSession(StoredAgents.named(acme, "assistant"));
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
        public void onEvent(TurnEvent event) {
            events.add(event);
        }

        @Override
        public void onEnded(Turn turn) {
            ended.add(turn);
        }

        @Override
        public void onEvent(SessionLifecycleEvent event) {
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

    private static AgentId reviewerOf(LocalManagementRuntime runtime) {
        return runtime.in(Scope.system(ACME)).agentManagement().findAgentByName("reviewer").orElseThrow().id();
    }
}
