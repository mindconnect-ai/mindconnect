package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;

/**
 * "Allow for this session" counts for the calls of the same tool that already wait in the turn, not
 * only for the calls to come: the person is not asked again for what they just allowed.
 */
@Timeout(30)
class ApprovalForSessionOfWaitingCallsTest {

    private static final AgentDefinition AGENT = AgentDefinition.of("operator", "Operates.", "You operate.")
            .withToolBindings(ToolBinding.of("deploy"));

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final AtomicInteger ran = new AtomicInteger();
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "deployed";
    }));
    private final Deque<TurnMessage> answers = new ArrayDeque<>(List.of(
            TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of("to", "a")),
                    ToolCall.of("c2", "deploy", Map.of("to", "b")))),
            TurnMessage.assistant("Both deployed.")));
    private final ModelGateway model = new ModelGateway() {
        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(answers.pop()), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void an_approval_for_the_session_lets_the_other_waiting_call_of_the_tool_run_too() throws Exception {
        try (SessionRuntime runtime = builder().build()) {
            TurnService turnService = registry.get(TurnService.class);
            Session session = runtime.open(SessionSpec.of(AGENT));
            Turn asking = bothAsking(turnService, runtime.run(TurnRequest.text(session.id(), "Deploy to a and b.")));
            assertThat(asking.interruptions()).extracting(Interruption::id).containsExactly("c1", "c2");

            turnService.submitResume(session.id(), List.of(InterruptionAnswer.approveForSession("c1")));

            Turn ended = turnService.awaitStandstill(asking.id(), Duration.ofSeconds(10));
            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ran).hasValue(2);
        }
    }

    @Test
    void an_approval_once_leaves_the_other_waiting_call_asking() throws Exception {
        try (SessionRuntime runtime = builder().build()) {
            TurnService turnService = registry.get(TurnService.class);
            Session session = runtime.open(SessionSpec.of(AGENT));
            Turn asking = bothAsking(turnService, runtime.run(TurnRequest.text(session.id(), "Deploy to a and b.")));

            turnService.submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

            Turn waiting = turnService.awaitStandstill(asking.id(), Duration.ofSeconds(10));
            assertThat(waiting.interruptions()).extracting(Interruption::id).containsExactly("c2");
        }
    }

    @Test
    void where_an_approval_for_the_session_does_not_count_the_other_waiting_call_still_asks() throws Exception {
        try (SessionRuntime runtime = builder().permissionRule(PermissionRule.ask("deploy")).build()) {
            TurnService turnService = registry.get(TurnService.class);
            Session session = runtime.open(SessionSpec.of(AGENT));
            Turn asking = bothAsking(turnService, runtime.run(TurnRequest.text(session.id(), "Deploy to a and b.")));

            turnService.submitResume(session.id(), List.of(InterruptionAnswer.approveForSession("c1")));

            Turn waiting = turnService.awaitStandstill(asking.id(), Duration.ofSeconds(10));
            assertThat(waiting.interruptions()).extracting(Interruption::id).containsExactly("c2");
        }
    }

    /**
     * The turn once both of its calls ask: {@code run} comes back as soon as the first one does, while
     * the call beside it is still on its way to its question.
     */
    private static Turn bothAsking(TurnService turnService, Turn atFirstQuestion) throws InterruptedException {
        TurnId turnId = atFirstQuestion.id();
        await(() -> turnService.findTurn(turnId).orElseThrow().interruptions().stream().map(Interruption::id).toList()
                .equals(List.of("c1", "c2")));
        return turnService.findTurn(turnId).orElseThrow();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private SessionRuntimeBuilder builder() {
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model).tool(deploy).agent(AGENT)
                .without(SessionTitleGeneratorPlugin.class);
    }
}
