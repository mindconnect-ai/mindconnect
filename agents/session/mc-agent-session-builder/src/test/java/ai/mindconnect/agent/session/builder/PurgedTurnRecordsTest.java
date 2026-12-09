package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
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
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The task queue in memory forgets a finished turn's records after the retention, and the session
 * goes on as before: its messages stay, the readers of turns and status answer from what is left,
 * and a new turn, a follow-up and a wait for idle work. A turn withdrawn while it stood in line and
 * forgotten since does not hide the turn before it that still waits for an approval. A turn forgotten
 * before its end was heard is still handed to whoever waits for it.
 */
@Timeout(60)
class PurgedTurnRecordsTest {

    /** Answers from a script, then with "Done.". */
    private static final class ScriptedGateway implements ModelGateway {
        private final Deque<TurnMessage> script = new ArrayDeque<>();

        synchronized void add(TurnMessage answer) {
            script.add(answer);
        }

        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("worker")
            .description("Works.")
            .instructions("You work.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(10);

    private final ScriptedGateway model = new ScriptedGateway();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
            .permissionRule(PermissionRule.ask("bash"))
            .setting(InstallationSetting.TASK_QUEUE_RETENTION, Duration.ofMillis(1))
            .setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, Duration.ofMillis(50))
            .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, PermissionPlugin.NO_APPROVAL_TIME_LIMIT)
            .without(SessionTitleGeneratorPlugin.class)
            .build();
    private final TurnService turnService = registry.get(TurnService.class);

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void a_session_whose_turn_records_were_forgotten_reads_and_goes_on_as_before() throws Exception {
        Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
        model.add(TurnMessage.assistant("Hello."));
        TurnId first = turns().submit(TurnRequest.text(session.id(), "Hi."), TurnListener.NOBODY);
        assertThat(stopped(first).status()).isEqualTo(TurnStatus.COMPLETED);

        forgotten(first);

        assertThat(runtime.sessionService().getMessages(session.id())).extracting(TurnMessage::text).containsExactly("Hi.", "Hello.");
        assertThat(turns().findTurn(first)).isEmpty();
        assertThat(turns().getMessages(session.id(), first)).extracting(TurnMessage::text).containsExactly("Hi.", "Hello.");
        assertThat(turns().findUnfinishedTurn(session.id())).isEmpty();
        assertThat(turns().getOpenInterruptions(session.id())).isEmpty();
        assertThat(turns().getWaitingMessages(session.id())).isEmpty();
        assertThat(turns().getSessionStatus(session.id())).isEqualTo(SessionStatus.IDLE);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);

        model.add(TurnMessage.assistant("Again."));
        assertThat(runtime.turnService().ask(session.id(), "Once more.")).isEqualTo("Again.");
        model.add(TurnMessage.assistant("And on."));
        Turn followUp = queued(session.id(), "Go on.");
        assertThat(stopped(followUp.id()).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(runtime.sessionService().getMessages(session.id())).extracting(TurnMessage::text)
                .containsExactly("Hi.", "Hello.", "Once more.", "Again.", "Go on.", "And on.");
    }

    @Test
    void a_forgotten_follow_up_that_was_withdrawn_does_not_hide_the_turn_before_it_that_waits() throws Exception {
        Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
        model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        TurnId waiting = turns().submit(TurnRequest.text(session.id(), "Run it."), TurnListener.NOBODY);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        Turn withdrawn = queued(session.id(), "And then this.");
        assertThat(turns().withdrawMessage(session.id(), withdrawn.id().value())).isTrue();

        forgotten(withdrawn.id());

        assertThat(turns().findUnfinishedTurn(session.id())).map(Turn::id).contains(waiting);
        assertThat(turns().getSessionStatus(session.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(turns().getOpenInterruptions(session.id())).extracting(Interruption::id).containsExactly("c1");
        // The next turn stands behind the one that waits, not beside it.
        Turn next = queued(session.id(), "Now this.");
        assertThat(turns().getWaitingMessages(session.id())).extracting(message -> message.text()).containsExactly("Now this.");
        assertThat(turns().findTurn(next.id()).orElseThrow().status()).isNotIn(TurnStatus.RUNNING, TurnStatus.COMPLETED);

        model.add(TurnMessage.assistant("Ran it."));
        model.add(TurnMessage.assistant("Did this."));
        // Waited for before it can end: once ended, the queue may forget it before a wait asked later finds it.
        CompletableFuture<Turn> nextStopped = CompletableFuture.supplyAsync(() -> stopped(next.id()));
        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("c1"))).turns().stream().findFirst()).contains(waiting);

        assertThat(nextStopped.get(10, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(runtime.sessionService().getMessages(session.id())).extracting(TurnMessage::text)
                .containsSubsequence("Run it.", "Ran it.", "Now this.", "Did this.")
                .doesNotContain("And then this.");
    }

    @Test
    void a_turn_forgotten_before_its_end_is_heard_is_still_told_to_its_listener_as_it_ended() throws Exception {
        Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
        model.add(TurnMessage.assistant("Hello."));

        FirstStop firstStop = new FirstStop(this::holdUntilForgotten);
        turnService.submit(TurnRequest.text(session.id(), "Hi."), firstStop);
        Turn turn = firstStop.stop().get(10, TimeUnit.SECONDS);

        assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.text()).isEqualTo("Hello.");
    }

    @Test
    void a_wait_begun_before_a_turn_ends_returns_the_turn_though_the_queue_forgets_it_at_once() {
        Session session = runtime.sessionService().open(SessionSpec.of(AGENT));
        model.add(TurnMessage.assistant("Hello."));

        Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Hi."));

        assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.text()).isEqualTo("Hello.");
    }

    /** A listener that holds the stream at a turn's end until the queue has forgotten the turn. */
    private void holdUntilForgotten(TurnEvent event) {
        if (event.endsTurn()) {
            try {
                forgotten(event.turnId().orElseThrow());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Waits until the queue has forgotten the turn's records. */
    private void forgotten(TurnId turnId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + LONG_ENOUGH.toMillis();
        while (turns().findTurn(turnId).isPresent() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertThat(turns().findTurn(turnId)).as("forgotten after the retention").isEmpty();
    }

    private TurnService turns() {
        return turnService;
    }

    /** Queues the message as the session's next turn and returns it as it stands then. */
    private Turn queued(ai.mindconnect.agent.SessionId sessionId, String message) {
        return turnService.findTurn(turnService.submit(
                ai.mindconnect.agent.session.domain.TurnRequest.text(sessionId, message), TurnListener.NOBODY)).orElseThrow();
    }

    /** The turn at its standstill. */
    private Turn stopped(ai.mindconnect.agent.loop.domain.TurnId turnId) {
        return turnService.awaitStandstill(turnId, LONG_ENOUGH);
    }
}
