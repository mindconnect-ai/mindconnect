package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The promise of steering: a message a turn accepted is never lost. A turn that goes on reads it;
 * a turn that ends before reading it — cancelled, failed — hands it on as the session's next turn.
 */
@Timeout(30)
class SteeringHandOverTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(10)
            .build();

    private static final List<ContentPart> SKIP_C = List.of(ContentPart.text("Skip vendor C."));

    private final ScriptedModel model = new ScriptedModel();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
            .permissionRule(PermissionRule.ask("bash"))
            .without(SessionTitleGeneratorPlugin.class).build();
    private final TurnService turnService = registry.get(TurnService.class);
    private final Session session = registry.get(SessionService.class).open(SessionSpec.of(ASSISTANT));

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void a_message_accepted_while_the_turn_gives_its_last_answer_is_read_by_the_same_turn() throws Exception {
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();

        assertThat(turnService.steer(turnId, SKIP_C)).isEqualTo(Steering.ACCEPTED);
        model.answer("A, B and C.");

        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.turnId()).isEqualTo(turnId);
        assertThat(next.userTexts()).containsExactly("Compare the vendors.", "Skip vendor C.");
        model.answer("A and B.");
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.findTurn(turnId).orElseThrow().text()).isEqualTo("A and B.");
    }

    @Test
    void a_message_accepted_by_a_turn_cancelled_while_it_runs_becomes_the_next_turn() throws Exception {
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(turnService.steer(turnId, SKIP_C)).isEqualTo(Steering.ACCEPTED);

        turnService.cancel(turnId);
        model.answer("Never read.");

        assertThatTheMessageBecameTheTurnAfter(turnId, TurnStatus.CANCELLED);
    }

    @Test
    void a_message_accepted_by_a_turn_cancelled_while_it_waits_for_an_approval_becomes_the_next_turn()
            throws Exception {
        model.callTool("bash", Map.of());
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Clean up."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(turnService.steer(turnId, SKIP_C)).isEqualTo(Steering.ACCEPTED);

        turnService.cancel(turnId);

        assertThatTheMessageBecameTheTurnAfter(turnId, TurnStatus.CANCELLED);
    }

    @Test
    void a_message_accepted_by_a_turn_that_fails_becomes_the_next_turn() throws Exception {
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(turnService.steer(turnId, SKIP_C)).isEqualTo(Steering.ACCEPTED);

        model.fail(new IllegalStateException("the provider is down"));

        assertThatTheMessageBecameTheTurnAfter(turnId, TurnStatus.FAILED);
    }

    @Test
    void a_turn_that_ended_with_nothing_waiting_hands_nothing_on() throws Exception {
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Compare the vendors."), TurnListener.NOBODY);
        model.nextRequest();

        turnService.cancel(turnId);
        model.answer("Never read.");

        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.steer(turnId, SKIP_C)).isEqualTo(Steering.TURN_NOT_RUNNING);
        assertThat(model.isAskedWithin(Duration.ofMillis(300))).isFalse();
        assertThat(turnService.getWaitingMessages(session.id())).isEmpty();
    }

    /** The model is asked by a new turn whose input is the message, and nothing is left waiting. */
    private void assertThatTheMessageBecameTheTurnAfter(TurnId ended, TurnStatus endedAs) throws Exception {
        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.turnId()).isNotEqualTo(ended);
        assertThat(next.messages().getLast().text()).isEqualTo("Skip vendor C.");
        model.answer("A and B.");
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.findTurn(ended).orElseThrow().status()).isEqualTo(endedAs);
        assertThat(turnService.findTurn(next.turnId()).orElseThrow().text()).isEqualTo("A and B.");
        assertThat(turnService.getMessages(session.id(), next.turnId())).first()
                .extracting(TurnMessage::text).isEqualTo("Skip vendor C.");
        assertThat(turnService.getWaitingMessages(session.id())).isEmpty();
    }
}
