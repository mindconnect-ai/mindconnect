package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A program that holds a session asks in it, steers its turn and waits for it through the handle,
 * without naming the session.
 */
@Timeout(30)
class SessionHandleTurnTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    private final ScriptedModel model = new ScriptedModel();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
            .without(SessionTitleGeneratorPlugin.class).build();
    private final SessionHandle session = runtime.openSession(SessionSpec.of(ASSISTANT));

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void asking_in_the_session_returns_the_answer_and_the_next_question_continues_the_conversation() {
        model.answer(TurnMessage.assistant("Hello."));
        model.answer(TurnMessage.assistant("Still here."));

        assertThat(session.ask("Hi")).isEqualTo("Hello.");
        assertThat(session.ask("Are you there?")).isEqualTo("Still here.");
        assertThat(model.requests().getLast().userTexts()).containsExactly("Hi", "Are you there?");
    }

    @Test
    void steering_the_session_reaches_the_turn_that_runs() throws Exception {
        TurnId turn = session.submit(SessionTurnRequest.text("Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();

        assertThat(session.steer("Skip vendor C.")).contains(turn);
        model.answer(TurnMessage.assistant("A, B and C."));

        assertThat(model.nextRequest().userTexts()).containsExactly("Compare the vendors.", "Skip vendor C.");
        model.answer(TurnMessage.assistant("A and B."));
        assertThat(runtime.turnService().awaitStandstill(turn).outcome().orElseThrow().text()).isEqualTo("A and B.");
    }

    @Test
    void steering_a_session_without_a_turn_underway_does_nothing() {
        assertThat(session.steer("Anyone there?")).isEmpty();
        assertThat(runtime.turnService().getWaitingMessages(session.getSessionId())).isEmpty();
    }

    @Test
    void waiting_for_the_session_for_a_while_gives_busy_until_its_turn_has_ended() throws Exception {
        session.submit(SessionTurnRequest.text("Hi"), TurnListener.NOBODY);
        model.nextRequest();

        assertThat(session.awaitIdle(Duration.ofMillis(200))).isEqualTo(SessionStatus.BUSY);

        model.answer(TurnMessage.assistant("Hello."));
        assertThat(session.awaitIdle(Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(session.getMessages()).extracting(TurnMessage::text).containsExactly("Hi", "Hello.");
    }
}
