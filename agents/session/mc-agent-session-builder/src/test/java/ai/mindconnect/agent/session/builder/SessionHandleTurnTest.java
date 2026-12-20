package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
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
    private static final AgentDefinition DEPLOYER = AgentDefinition.of("deployer", "any")
            .withDescription("Deploys.")
            .withInstructions("You deploy.")
            .withToolBindings(List.of(ToolBinding.of("deploy")))
            .withMaxRounds(5);

    private final ScriptedModel model = new ScriptedModel();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
            .tool(Tool.of(new ToolDefinition("deploy", "Deploys.", Map.of("type", "object")), call -> "deployed"))
            .permissionRule(PermissionRule.ask("deploy"))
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
        TurnId turn = session.submit(SessionTurnRequest.text("Compare the vendors."), TurnListener.NOBODY).turnId();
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
        assertThat(runtime.turnService().getWaitingMessages(session.sessionId())).isEmpty();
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

    @Test
    void resuming_the_session_answers_its_waiting_turn_and_returns_it_once_it_has_ended() {
        model.callTool("deploy", Map.of()).answer("Deployed.");
        try (SessionHandle deployer = runtime.openSession(SessionSpec.of(DEPLOYER))) {
            Turn waiting = deployer.run(SessionTurnRequest.text("Deploy."));
            assertThat(waiting.waitsForAnswer()).isTrue();

            Turn ended = deployer.resume(List.of(InterruptionAnswer.approve(waiting.interruptions().getFirst().id())));

            assertThat(ended.id()).isEqualTo(waiting.id());
            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.text()).isEqualTo("Deployed.");
        }
    }

    @Test
    void a_turn_is_found_by_its_id_through_its_session_and_not_through_another() {
        model.answer("Hello.");
        Turn turn = session.run(SessionTurnRequest.text("Hi"));

        try (SessionHandle other = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            assertThat(session.findTurn(turn.id())).map(found -> found.getTurn().text()).contains("Hello.");
            assertThat(other.findTurn(turn.id())).isEmpty();
            assertThat(session.findTurn(TurnId.random())).isEmpty();
        }
    }

    @Test
    void a_submitted_turn_is_held_as_a_handle_that_waits_for_it_and_reads_what_it_wrote() {
        model.answer("Hello.");

        TurnHandle turn = session.submit(SessionTurnRequest.text("Hi"), TurnListener.NOBODY);

        assertThat(turn.awaitStandstill().status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.getTurn().text()).isEqualTo("Hello.");
        assertThat(turn.awaitStandstill(Duration.ofSeconds(1)).id()).isEqualTo(turn.turnId());
        assertThat(turn.getMessages()).extracting(TurnMessage::text).containsExactly("Hi", "Hello.");
        assertThat(session.findUnfinishedTurn()).isEmpty();
    }

    @Test
    void the_unfinished_turn_is_the_one_that_runs_and_one_in_line_behind_it_is_cancelled_through_its_own_handle()
            throws Exception {
        TurnHandle first = session.submit(SessionTurnRequest.text("First."), TurnListener.NOBODY);
        model.nextRequest();
        TurnHandle second = session.submit(SessionTurnRequest.text("Second."), TurnListener.NOBODY);

        assertThat(session.findUnfinishedTurn()).map(TurnHandle::turnId).contains(first.turnId());
        assertThat(session.getWaitingMessages()).extracting(WaitingMessage::turnId).containsExactly(second.turnId());

        second.cancel();
        model.answer("Done first.");

        assertThat(first.awaitStandstill().status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(second.awaitStandstill().status()).isEqualTo(TurnStatus.CANCELLED);
        assertThat(session.getMessages()).extracting(TurnMessage::text).containsExactly("First.", "Done first.");
    }

    @Test
    void a_turn_handle_steers_its_turn() throws Exception {
        TurnHandle turn = session.submit(SessionTurnRequest.text("Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();

        assertThat(turn.steer(List.of(ContentPart.text("Skip vendor C.")))).isEqualTo(Steering.ACCEPTED);
        model.answer(TurnMessage.assistant("A, B and C."));

        assertThat(model.nextRequest().userTexts()).containsExactly("Compare the vendors.", "Skip vendor C.");
        model.answer(TurnMessage.assistant("A and B."));
        assertThat(turn.awaitStandstill().text()).isEqualTo("A and B.");
        assertThat(turn.steer(List.of(ContentPart.text("Too late.")))).isEqualTo(Steering.TURN_NOT_RUNNING);
    }

    @Test
    void a_waiting_message_is_withdrawn_once() throws Exception {
        TurnHandle first = session.submit(SessionTurnRequest.text("First."), TurnListener.NOBODY);
        model.nextRequest();
        TurnHandle second = session.submit(SessionTurnRequest.text("Second."), TurnListener.NOBODY);
        session.submit(SessionTurnRequest.text("Third."), TurnListener.NOBODY);
        assertThat(session.getWaitingMessages()).extracting(WaitingMessage::text).containsExactly("Second.", "Third.");

        assertThat(session.withdrawMessage(second.turnId().value())).isTrue();
        assertThat(session.withdrawMessage(second.turnId().value())).isFalse();

        assertThat(session.getWaitingMessages()).extracting(WaitingMessage::text).containsExactly("Third.");
        model.answer("Done first.").answer("Done third.");
        assertThat(first.awaitStandstill().status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void what_a_turn_asks_is_listed_and_answered_by_the_session_and_its_handle_waits_for_it() {
        model.callTool("deploy", Map.of()).answer("Deployed.").callTool("deploy", Map.of()).answer("Again.");
        try (SessionHandle deployer = runtime.openSession(SessionSpec.of(DEPLOYER))) {
            Turn waiting = deployer.run(SessionTurnRequest.text("Deploy."));
            assertThat(deployer.getOpenInterruptions()).isEqualTo(waiting.interruptions());
            TurnHandle turn = deployer.findUnfinishedTurn().orElseThrow();
            assertThat(turn.turnId()).isEqualTo(waiting.id());

            Turn ended = deployer.resume(List.of(InterruptionAnswer.approve(waiting.interruptions().getFirst().id())));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.text()).isEqualTo("Deployed.");
            assertThat(deployer.getOpenInterruptions()).isEmpty();

            Turn again = deployer.run(SessionTurnRequest.text("Deploy again."));
            TurnHandle next = deployer.findTurn(again.id()).orElseThrow();
            assertThat(deployer.submitResume(List.of(InterruptionAnswer.approve(again.interruptions().getFirst().id())))
                    .turns()).containsExactly(next.turnId());
            assertThat(next.awaitStandstill().text()).isEqualTo("Again.");
        }
    }

    @Test
    void a_listener_put_on_a_turn_hears_it_and_is_let_go_of_by_the_handle_once_the_turn_has_ended() throws Exception {
        PluginSessionRuntime held = (PluginSessionRuntime) runtime;
        TurnHandle turn = session.submit(SessionTurnRequest.text("Hi"), TurnListener.NOBODY);
        model.nextRequest();
        List<Turn> ended = new CopyOnWriteArrayList<>();
        turn.listen(new TurnListener() {
            @Override
            public void onEvent(TurnEvent event) {
            }

            @Override
            public void onEnded(Turn turn) {
                ended.add(turn);
            }
        });

        model.answer("Hello.");

        assertThat(turn.awaitStandstill().status()).isEqualTo(TurnStatus.COMPLETED);
        long deadline = System.currentTimeMillis() + 10_000;
        while (ended.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(ended).extracting(Turn::id).containsExactly(turn.turnId());
        while (held.holds(session) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(held.holds(session)).as("the handle keeps nothing for the ended turn").isFalse();
    }

    @Test
    void a_closed_turn_subscription_is_let_go_of_by_the_handle_and_the_runtime() throws Exception {
        PluginSessionRuntime held = (PluginSessionRuntime) runtime;
        TurnHandle turn = session.submit(SessionTurnRequest.text("Hi"), TurnListener.NOBODY);
        model.nextRequest();
        Subscription subscription = turn.listen(event -> { });
        assertThat(held.holds(session)).isTrue();

        subscription.close();
        subscription.close();

        assertThat(held.holds(session)).as("it listens to nothing any more").isFalse();
        turn.listen(event -> { });
        assertThat(held.holds(session)).as("held again for a new listener").isTrue();
        model.answer("Hello.");
        assertThat(turn.awaitStandstill().status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void a_turn_handle_steers_with_text() throws Exception {
        TurnHandle turn = session.submit(SessionTurnRequest.text("Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();

        assertThat(turn.steer("Skip vendor C.")).isEqualTo(Steering.ACCEPTED);
        model.answer(TurnMessage.assistant("A, B and C."));

        assertThat(model.nextRequest().userTexts()).containsExactly("Compare the vendors.", "Skip vendor C.");
        model.answer(TurnMessage.assistant("A and B."));
        assertThat(turn.awaitStandstill().text()).isEqualTo("A and B.");
    }

    @Test
    void a_turn_handle_of_a_closed_session_handle_does_nothing_more_but_still_names_its_turn() {
        model.answer("Hello.");
        TurnHandle turn = session.submit(SessionTurnRequest.text("Hi"), TurnListener.NOBODY);
        turn.awaitStandstill();

        session.close();

        assertThat(turn.turnId()).isNotNull();
        assertThatThrownBy(turn::getTurn).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(turn::cancel).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> turn.listen(TurnListener.NOBODY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(session::findUnfinishedTurn).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> turn.steer("Too late.")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> session.withdrawMessage("any")).isInstanceOf(IllegalStateException.class);
    }
}
