package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;

/**
 * A turn stands still when nothing of it works any more: every call of it has ended or asks. One
 * call that asks while another still runs is no standstill — the question is told and listed at
 * once, but whoever waits for the turn gets it with all it asks.
 */
@Timeout(30)
class TurnStandstillTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("operator")
            .description("Operates.")
            .instructions("You operate.")
            .model("any")
            .toolBindings(ToolBinding.of("deploy"), ToolBinding.of("build"))
            .build();

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final CountDownLatch building = new CountDownLatch(1);
    private final CountDownLatch built = new CountDownLatch(1);
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed"));
    /** Runs until the test lets it end. */
    private final Tool build = Tool.of("build", "Builds.", Schema.object(), arguments -> {
        building.countDown();
        try {
            built.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "built";
    });
    private final Deque<TurnMessage> answers = new ArrayDeque<>();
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

    /** Hears the turn: each question the moment it is asked, and each standstill for an answer. */
    private static final class Heard implements TurnListener {
        final CountDownLatch asked = new CountDownLatch(1);
        final List<List<String>> waiting = new CopyOnWriteArrayList<>();

        @Override
        public void event(TurnEvent event) {
            if (event.event() instanceof TurnInterruptionEvent) {
                asked.countDown();
            }
        }

        @Override
        public void waiting(Turn turn) {
            waiting.add(turn.interruptions().stream().map(Interruption::id).toList());
        }
    }

    @Test
    void a_turn_one_call_of_which_asks_while_another_still_runs_stands_still_only_once_that_one_has_ended() throws Exception {
        answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of()), ToolCall.of("c2", "build", Map.of()))));
        try (SessionRuntime runtime = builder().build()) {
            TurnService turnService = registry.get(TurnService.class);
            Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
            Heard heard = new Heard();
            TurnId turnId = runtime.turnService().submit(TurnRequest.text(session.id(), "Build and deploy."), heard);
            assertThat(heard.asked.await(10, TimeUnit.SECONDS)).as("the question is told the moment it is asked").isTrue();
            assertThat(building.await(10, TimeUnit.SECONDS)).isTrue();

            // It asks and works: the question is listed, the turn does not stand still, nobody is told that it waits.
            Turn working = turnService.awaitStandstill(turnId, Duration.ofMillis(300));
            assertThat(working.standsStill()).isFalse();
            assertThat(working.waitsForAnswer()).isFalse();
            assertThat(working.status()).isIn(TurnStatus.RUNNING, TurnStatus.WAITING);
            assertThat(working.interruptions()).extracting(Interruption::id).containsExactly("c1");
            // The status shows the question at once; a wait for the session still waits until nothing works.
            assertThat(turnService.getSessionStatus(session.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
            assertThat(turnService.awaitIdle(session.id(), Duration.ofMillis(300))).isEqualTo(SessionStatus.BUSY);
            assertThat(heard.waiting).isEmpty();

            built.countDown();

            Turn still = turnService.awaitStandstill(turnId, Duration.ofSeconds(10));
            assertThat(still.standsStill()).isTrue();
            assertThat(still.status()).isEqualTo(TurnStatus.INTERRUPTED);
            assertThat(still.interruptions()).extracting(Interruption::id).containsExactly("c1");
            assertThat(turnService.awaitIdle(session.id(), Duration.ofSeconds(10))).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        }
    }

    @Test
    void a_blocking_run_comes_back_with_every_question_of_calls_that_ask_side_by_side() {
        for (int i = 0; i < 20; i++) {
            answers.clear();
            answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of("to", "a")),
                    ToolCall.of("c2", "deploy", Map.of("to", "b")), ToolCall.of("c3", "deploy", Map.of("to", "c")))));
            try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).tool(deploy, build).agent(AGENT)
                    .without(SessionTitleGeneratorPlugin.class).build()) {
                Session session = runtime.sessionService().open(SessionSpec.of(AGENT));

                Turn asking = runtime.turnService().run(TurnRequest.text(session.id(), "Deploy everywhere."));

                assertThat(asking.status()).isEqualTo(TurnStatus.INTERRUPTED);
                assertThat(asking.interruptions()).extracting(Interruption::id).containsExactly("c1", "c2", "c3");
            }
        }
    }

    @Test
    void a_turn_is_told_waiting_when_it_stands_still_and_again_when_it_stands_still_anew() throws Exception {
        answers.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of("to", "a")),
                ToolCall.of("c2", "deploy", Map.of("to", "b")))));
        answers.add(TurnMessage.assistant("Deployed."));
        try (SessionRuntime runtime = builder().build()) {
            TurnService turnService = registry.get(TurnService.class);
            Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
            Heard heard = new Heard();
            TurnId turnId = runtime.turnService().submit(TurnRequest.text(session.id(), "Deploy to a and b."), heard);
            turnService.awaitStandstill(turnId, Duration.ofSeconds(10));

            Turn afterFirst = runtime.turnService().resume(turnId, InterruptionAnswer.approve("c1"));
            assertThat(afterFirst.interruptions()).extracting(Interruption::id).containsExactly("c2");
            Turn done = runtime.turnService().resume(turnId, InterruptionAnswer.approve("c2"));

            assertThat(done.status()).isEqualTo(TurnStatus.COMPLETED);
            // Never with the first question alone: the turn did not stand still while the second call was on its way.
            assertThat(new ArrayList<>(heard.waiting)).containsExactly(List.of("c1", "c2"), List.of("c2"));
        }
    }

    private SessionRuntimeBuilder builder() {
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model).tool(deploy, build).agent(AGENT)
                .without(SessionTitleGeneratorPlugin.class);
    }
}
