package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A turn that is stopped leaves no call without a result, and the result is part of that turn: it
 * carries the turn's id and stands before anything the session's next turn writes, however soon
 * that turn follows.
 */
@Timeout(30)
class CancelledTurnOpenCallTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("operator")
            .description("Operates.")
            .instructions("You operate.")
            .model("any")
            .toolBindings(ToolBinding.of("wait"), ToolBinding.of("deploy"))
            .build();

    private final ScriptedModel model = new ScriptedModel();
    private final CountDownLatch waiting = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .agent(AGENT)
            .tool(Tool.of("wait", "Waits.", Schema.object(), arguments -> {
                waiting.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "waited";
            }))
            .tool(Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed")))
            .without(SessionTitleGeneratorPlugin.class).build();
    private final TurnService turnService = registry.get(TurnService.class);
    private final Session session = runtime.sessionService().open(SessionSpec.of(AGENT));

    @AfterEach
    void close() {
        release.countDown();
        runtime.close();
    }

    @RepeatedTest(20)
    void a_turn_stopped_while_its_tool_runs_closes_the_call_before_the_follow_up_in_line_begins() throws Exception {
        TurnId stopped = turnWhoseToolRuns();
        TurnId followUp = turnService.submit(TurnRequest.text(session.id(), "And then?"), TurnListener.NOBODY);

        turnService.cancel(stopped);

        assertTheCallIsClosedBeforeTheNextTurn(stopped, followUp);
    }

    @RepeatedTest(20)
    void a_turn_stopped_while_its_tool_runs_closes_the_call_before_the_turn_its_steering_message_becomes()
            throws Exception {
        TurnId stopped = turnWhoseToolRuns();
        assertThat(turnService.steer(stopped, List.of(ContentPart.text("And then?")))).isEqualTo(Steering.ACCEPTED);

        turnService.cancel(stopped);

        assertTheCallIsClosedBeforeTheNextTurn(stopped, model.nextRequest().turnId());
    }

    @RepeatedTest(20)
    void a_turn_stopped_while_it_waits_for_an_approval_closes_the_call_before_the_follow_up_in_line_begins()
            throws Exception {
        model.callTool("c1", "deploy", Map.of());
        TurnId stopped = turnService.submit(TurnRequest.text(session.id(), "Deploy it."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        TurnId followUp = turnService.submit(TurnRequest.text(session.id(), "And then?"), TurnListener.NOBODY);

        turnService.cancel(stopped);

        assertTheCallIsClosedBeforeTheNextTurn(stopped, followUp);
    }

    /** A turn that called the slow tool, which runs and does not return. */
    private TurnId turnWhoseToolRuns() throws InterruptedException {
        model.callTool("c1", "wait", Map.of());
        TurnId turnId = turnService.submit(TurnRequest.text(session.id(), "Wait for it."), TurnListener.NOBODY);
        model.nextRequest();
        assertThat(waiting.await(10, TimeUnit.SECONDS)).isTrue();
        return turnId;
    }

    private void assertTheCallIsClosedBeforeTheNextTurn(TurnId stopped, TurnId next) throws Exception {
        model.answer("Next.");
        assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.findTurn(next).orElseThrow().text()).isEqualTo("Next.");
        List<TurnMessage> said = registry.get(SessionStore.class).messages(session.id());
        List<TurnMessage> results = said.stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).toList();
        assertThat(results).as("the stopped call has one result").hasSize(1);
        TurnMessage result = results.getFirst();
        assertThat(result.text()).contains("Cancelled by user");
        assertThat(result.turnId()).as("the result belongs to the turn that was stopped").isEqualTo(stopped);
        TurnMessage opening = said.stream().filter(message -> next.equals(message.turnId())).findFirst().orElseThrow();
        assertThat(said.indexOf(result)).as("the result stands before the next turn's first message")
                .isLessThan(said.indexOf(opening));
    }
}
