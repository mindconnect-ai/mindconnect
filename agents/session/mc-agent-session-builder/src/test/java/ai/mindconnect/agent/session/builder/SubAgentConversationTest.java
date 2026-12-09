package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * A sub-agent that is steered, resumed, followed up or continued after its round cap sees its own
 * conversation so far in its next model call — whatever memory strategy its agent has: the session
 * of a sub-agent is its task.
 */
@Timeout(60)
class SubAgentConversationTest {

    private static final String OPERATES = "You operate.";
    private static final AgentDefinition LEAD = AgentDefinition.builder()
            .name("lead")
            .description("Delegates.")
            .instructions("You lead.")
            .model("any")
            .maxRounds(5)
            .subAgents(List.of("operator"))
            .build();

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final ScriptedModel operator = new ScriptedModel();
    private final ScriptedModel model = new ScriptedModel().forAgent(OPERATES, operator);

    @ParameterizedTest
    @ValueSource(strings = {"none", "window"})
    void a_message_steered_into_the_running_turn_comes_after_the_brief_and_the_tool_results(String memory)
            throws InterruptedException {
        try (SessionRuntime runtime = runtime(memory, 5)) {
            Session lead = runtime.sessionService().open(SessionSpec.of(LEAD));
            List<TurnEvent> heard = new CopyOnWriteArrayList<>();
            runtime.sessionService().listen(lead.id(), SessionRecording.ofEvents(heard::add));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                    .callTool("send_to_agent", Map.of("session", "operator-1", "message", "Use -v."))
                    .answer("Started it.");
            operator.callTool("bash", Map.of());
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run.")).status()).isEqualTo(TurnStatus.COMPLETED);

            Turn waiting = waitingBackgroundTurn(heard);
            operator.answer("Ran it with -v.");
            model.answer("Noted.");
            runtime.turnService().resume(waiting.id(), InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));

            ScriptedModel.Request steered = operator.requests().get(1);
            assertThat(steered.messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Run it.", "ran bash", "Use -v.");
            assertThat(steered.messages()).anyMatch(message -> message.type() == TurnMessage.Type.TOOL_CALL);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "window"})
    void a_turn_resumed_after_an_approval_still_has_its_brief(String memory) throws InterruptedException {
        try (SessionRuntime runtime = runtime(memory, 5)) {
            Session lead = runtime.sessionService().open(SessionSpec.of(LEAD));
            List<TurnEvent> heard = new CopyOnWriteArrayList<>();
            runtime.sessionService().listen(lead.id(), SessionRecording.ofEvents(heard::add));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                    .answer("Started it.");
            operator.callTool("bash", Map.of());
            runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run."));

            Turn waiting = waitingBackgroundTurn(heard);
            operator.answer("Ran it.");
            model.answer("Noted.");
            runtime.turnService().resume(waiting.id(), InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));

            assertThat(operator.requests().get(1).messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Run it.", "ran bash");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "window"})
    void a_follow_up_after_the_turn_ended_sees_the_earlier_turn(String memory) {
        try (SessionRuntime runtime = runtime(memory, 5)) {
            Session lead = runtime.sessionService().open(SessionSpec.of(LEAD));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("Done.");
            operator.callTool("date", Map.of()).answer("Ran it.");
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run.")).status()).isEqualTo(TurnStatus.COMPLETED);

            model.callTool("send_to_agent", Map.of("session", "operator-1", "message", "Now with -v."))
                    .answer("Done again.");
            operator.answer("Ran it with -v.");
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Again, verbose.")).status()).isEqualTo(TurnStatus.COMPLETED);

            assertThat(operator.requests().getLast().messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Run it.", "ran date", "Ran it.", "Now with -v.");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "window"})
    void a_sub_agent_continued_after_its_round_cap_sees_the_turn_the_cap_ended(String memory) {
        try (SessionRuntime runtime = runtime(memory, 1)) {
            Session lead = runtime.sessionService().open(SessionSpec.of(LEAD));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("It stopped.");
            operator.callTool("date", Map.of()).callTool("date", Map.of());
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run.")).status()).isEqualTo(TurnStatus.COMPLETED);

            model.callTool("send_to_agent", Map.of("session", "operator-1", "message", "Finish the brief."))
                    .answer("Finished.");
            operator.answer("Here is the rest.");
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Have it finish.")).status()).isEqualTo(TurnStatus.COMPLETED);

            assertThat(operator.requests().getLast().messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Run it.", "ran date", "Finish the brief.");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"none"})
    void a_sub_agent_at_its_round_cap_answers_and_its_caller_reads_the_answer_with_a_note(String memory) {
        try (SessionRuntime runtime = runtime(memory, 1)) {
            Session lead = runtime.sessionService().open(SessionSpec.of(LEAD));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("It ran.");
            operator.callTool("date", Map.of()).answer("Ran date; the rest is open.");
            assertThat(runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run.")).status()).isEqualTo(TurnStatus.COMPLETED);

            assertThat(operator.requests()).extracting(ScriptedModel.Request::toolChoice)
                    .containsExactly(ToolChoice.AUTO, ToolChoice.NONE);
            TurnMessage result = model.requests().getLast().messages().stream()
                    .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).findFirst().orElseThrow();
            assertThat(result.failed()).isFalse();
            assertThat(result.text()).contains("Ran date; the rest is open.").contains("round cap of 1");
        }
    }

    private SessionRuntime runtime(String memory, int maxRounds) {
        AgentDefinition operatorAgent = AgentDefinition.builder()
                .name("operator")
                .description("Runs commands.")
                .instructions(OPERATES)
                .model("any")
                .toolBindings(List.of(ToolBinding.of("bash"), ToolBinding.of("date")))
                .maxRounds(maxRounds)
                .metadata("memory", Map.of("strategy", memory))
                .build();
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model).agent(operatorAgent)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .tool(Tool.of(new ToolDefinition("date", "Tells the date.", Map.of("type", "object")),
                        call -> "ran date"))
                .permissionRule(PermissionRule.ask("bash"))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    /** The background sub-agent's turn, once it waits for the approval of its bash call. */
    private Turn waitingBackgroundTurn(List<TurnEvent> heard)
            throws InterruptedException {
        await(() -> heard.stream().anyMatch(event -> event.is(EventType.SUB_AGENT_STARTED)));
        TurnService turnService = registry.get(TurnService.class);
        TurnId background = heard.stream().filter(event -> event.is(EventType.SUB_AGENT_STARTED))
                .findFirst().orElseThrow().turnId().orElseThrow();
        await(() -> turnService.findTurn(background).map(Turn::waitsForAnswer).orElse(false));
        return turnService.findTurn(background).orElseThrow();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
