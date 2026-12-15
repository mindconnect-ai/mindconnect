package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;

/**
 * A program finds a session that exists by its id and holds it as if it had opened it, lists a
 * user's sessions, and sees the sessions its session's agent opened for sub-agents.
 */
@Timeout(30)
class SessionHandleLookupTest {

    private static final String OPERATES = "You operate.";
    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Delegates.")
            .withInstructions("You lead.")
            .withMaxRounds(5)
            .withSubAgents(List.of("operator"));
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions(OPERATES)
            .withMaxRounds(5);
    private static final UserId ADA = UserId.of("ada");

    private final ScriptedModel operator = new ScriptedModel();
    private final ScriptedModel model = new ScriptedModel().forAgent(OPERATES, operator);
    private final PluginSessionRuntime runtime = (PluginSessionRuntime) new SessionRuntimeBuilder().modelGateway(model)
            .agent(OPERATOR).without(SessionTitleGeneratorPlugin.class).build();

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void a_session_found_by_its_id_continues_the_conversation() {
        model.answer("Hello.").answer("Still here.");
        SessionId id;
        try (SessionHandle opened = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            id = opened.sessionId();
            opened.ask("Hi");
        }

        try (SessionHandle found = runtime.openExistingSession(id).orElseThrow()) {
            assertThat(found.sessionId()).isEqualTo(id);
            assertThat(found.ask("Are you there?")).isEqualTo("Still here.");
            assertThat(found.getMessages()).extracting(TurnMessage::text)
                    .containsExactly("Hi", "Hello.", "Are you there?", "Still here.");
        }
    }

    @Test
    void no_session_is_found_under_an_unknown_id() {
        assertThat(runtime.openExistingSession(SessionId.of("nowhere"))).isEmpty();
    }

    @Test
    void closing_the_runtime_closes_the_handles_it_found() {
        SessionId id = runtime.openSession(SessionSpec.of(ASSISTANT)).sessionId();
        SessionHandle found = runtime.openExistingSession(id).orElseThrow();
        SessionHandle listening = runtime.openExistingSession(id).orElseThrow();
        listening.listen(SessionRecording.ofEvents(event -> { }));
        assertThat(runtime.holds(found)).as("it holds nothing to let go of").isFalse();
        assertThat(runtime.holds(listening)).isTrue();

        runtime.close();

        assertThat(runtime.holds(listening)).isFalse();
        assertThatThrownBy(found::getMessages).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(listening::getMessages).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_handle_that_was_not_closed_is_held_only_while_it_listens() {
        SessionHandle handle = runtime.openSession(SessionSpec.of(ASSISTANT));
        assertThat(runtime.holds(handle)).isFalse();

        handle.listen(SessionRecording.ofEvents(event -> { }));
        assertThat(runtime.holds(handle)).isTrue();

        handle.close();
        assertThat(runtime.holds(handle)).isFalse();
    }

    @Test
    void a_closed_handle_does_nothing_more_but_still_names_its_session() {
        SessionHandle handle = runtime.openSession(SessionSpec.of(ADA, ASSISTANT));
        handle.close();

        assertThatThrownBy(() -> handle.ask("Hi")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> handle.listen(SessionRecording.ofEvents(event -> { })))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::getMessages).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::cancel).isInstanceOf(IllegalStateException.class);
        handle.close();     // a second close does nothing
        assertThat(handle.getSession().id()).isEqualTo(handle.sessionId());
        assertThat(handle.getSession().userId()).isEqualTo(ADA);
    }

    @Test
    void a_closed_runtime_hands_out_no_handle() {
        SessionId id = runtime.openSession(SessionSpec.of(ASSISTANT)).sessionId();

        runtime.close();

        assertThatThrownBy(() -> runtime.openSession(SessionSpec.of(ASSISTANT))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> runtime.openExistingSession(id)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_fork_is_a_handle_on_a_copy_of_the_session_held_by_the_runtime() {
        model.answer("Hello.").answer("In the fork.");
        SessionHandle fork;
        try (SessionHandle opened = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            opened.ask("Hi");
            fork = opened.fork();

            assertThat(fork.sessionId()).isNotEqualTo(opened.sessionId());
            assertThat(fork.ask("And now?")).isEqualTo("In the fork.");
            assertThat(fork.getMessages()).extracting(TurnMessage::text)
                    .containsExactly("Hi", "Hello.", "And now?", "In the fork.");
            assertThat(opened.getMessages()).extracting(TurnMessage::text).containsExactly("Hi", "Hello.");
            fork.listen(SessionRecording.ofEvents(event -> { }));
        }
        assertThat(runtime.holds(fork)).as("closing the source leaves the fork open").isTrue();

        runtime.close();

        assertThat(runtime.holds(fork)).isFalse();
        assertThatThrownBy(fork::getMessages).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_users_sessions_are_listed_newest_first_and_not_another_users() {
        Session first = runtime.openSession(SessionSpec.of(ADA, ASSISTANT)).getSession();
        Session second = runtime.openSession(SessionSpec.of(ADA, ASSISTANT)).getSession();
        runtime.openSession(SessionSpec.of(UserId.of("bob"), ASSISTANT));

        assertThat(runtime.sessionService().getSessions(ADA)).extracting(Session::id).containsExactly(second.id(), first.id());
    }

    @Test
    void the_sessions_of_sub_agents_are_listed_with_their_names_and_their_turns_are_found_through_the_caller()
            throws InterruptedException {
        try (SessionHandle lead = runtime.openSession(SessionSpec.of(LEAD));
             SessionHandle other = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            List<TurnEvent> heard = new CopyOnWriteArrayList<>();
            lead.listen(SessionRecording.ofEvents(heard::add));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("Done.");
            operator.answer("Ran it.");

            lead.run(SessionTurnRequest.text("Have it run."));

            assertThat(lead.getSubAgentSessions()).singleElement().satisfies(sub -> {
                assertThat(sub.parentId()).contains(lead.sessionId());
                assertThat(sub.subAgentSessionName()).contains("operator-1");
            });
            assertThat(other.getSubAgentSessions()).isEmpty();
            await(() -> heard.stream().anyMatch(event -> event.is(EventType.SUB_AGENT_STARTED)));
            TurnId subTurn = heard.stream().filter(event -> event.is(EventType.SUB_AGENT_STARTED))
                    .findFirst().orElseThrow().turnId().orElseThrow();
            assertThat(lead.findTurn(subTurn)).map(found -> found.getTurn().sessionId())
                    .contains(lead.getSubAgentSessions().getFirst().id());
            assertThat(other.findTurn(subTurn)).isEmpty();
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
