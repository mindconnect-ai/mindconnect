package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A program that holds a session: opens and resumes it, finds and follows the turn that is under
 * way, steers it while it runs, and queues what comes after it.
 */
@Timeout(30)
class SessionRuntimeSteeringTest {

    private static final AgentDefinition ASSISTANT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"),
            List.of(ToolBinding.of("lookup"), ToolBinding.of("slow"), ToolBinding.of("bash")), 10, Map.of());

    private final ScriptedModel model = new ScriptedModel();
    private final CountDownLatch slowToolStarted = new CountDownLatch(1);
    private final CountDownLatch slowToolMayEnd = new CountDownLatch(1);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .tool(Tool.of(new ToolDefinition("lookup", "Looks vendors up.", Map.of("type", "object")),
                    call -> "vendors A, B, C"))
            .tool(Tool.of(new ToolDefinition("slow", "Takes its time.", Map.of("type", "object")), call -> {
                slowToolStarted.countDown();
                try {
                    slowToolMayEnd.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "slow result";
            }))
            .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
            .permissionRule(PermissionRule.allow("lookup"), PermissionRule.allow("slow"), PermissionRule.ask("bash"))
            .without(SessionTitleGeneratorPlugin.class).build();
    private final SessionService sessionService = registry.get(SessionService.class);
    private final TurnService turnService = registry.get(TurnService.class);

    @AfterEach
    void close() {
        runtime.close();
    }

    private static List<ContentPart> said(String message) {
        return List.of(ContentPart.text(message));
    }

    private static TurnMessage calls(String toolName) {
        return TurnMessage.toolCalls(List.of(ToolCall.of("c-" + toolName, toolName, Map.of())));
    }

    /** The session's events as they come, to look at afterwards. */
    private List<SessionEvent> heard(Session session) {
        List<SessionEvent> heard = new CopyOnWriteArrayList<>();
        Subscription ignored = sessionService.subscribe(session.id(), heard::add);
        return heard;
    }

    // ── sessions ───────────────────────────────────────────────────────────

    @Test
    void an_opened_session_is_found_again_by_its_id() {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));

        assertThat(runtime.getSession(session.id())).isEqualTo(session);
        assertThat(session.agent().name()).isEqualTo("assistant");
    }

    @Test
    void resuming_a_session_that_does_not_exist_names_its_id() {
        assertThatThrownBy(() -> runtime.getSession(SessionId.of("no-such-session")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no-such-session");
    }

    // ── the turn under way ─────────────────────────────────────────────────

    @Test
    void the_unfinished_turn_is_the_running_one_then_the_waiting_one_and_none_once_it_ended() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn running = queued(session.id(), "Run it");
        model.nextRequest();

        assertThat(turnService.unfinishedTurn(session.id())).hasValueSatisfying(turn -> assertThat(turn.id()).isEqualTo(running.id()));

        model.answer(calls("bash"));
        Turn waiting = stood(running.id(), event -> { });
        assertThat(turnService.unfinishedTurn(session.id())).hasValueSatisfying(turn -> {
            assertThat(turn.id()).isEqualTo(running.id());
            assertThat(turn.status()).isEqualTo(TurnStatus.INTERRUPTED);
        });

        model.answer(TurnMessage.assistant("Done."));
        runtime.answer(waiting.id(), InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));
        assertThat(turnService.unfinishedTurn(session.id())).isEmpty();
    }

    @Test
    void attaching_to_a_running_turn_hands_on_its_events_and_returns_when_it_ends() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn running = queued(session.id(), "Hi");
        model.nextRequest();
        List<StreamEvent> told = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> attached = CompletableFuture.supplyAsync(
                () -> stood(running.id(), event -> told.add(event.event())));
        Thread.sleep(200);
        model.answer(TurnMessage.assistant("Hello."));

        Turn ended = attached.get(10, TimeUnit.SECONDS);
        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Hello.");
        assertThat(told).filteredOn(TurnStreamEvent.MessageWritten.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.MessageWritten) event).message().text())
                .contains("Hello.");
    }

    @Test
    void attaching_to_a_turn_that_waits_for_an_answer_returns_at_once() {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        model.answer(calls("bash"));
        Turn waiting = runtime.run(TurnRequest.text(session.id(), "Run it"));

        Turn attached = stood(waiting.id(), event -> { });

        assertThat(attached.waitsForAnswer()).isTrue();
        assertThat(attached.interruptions()).hasSize(1);
    }

    @Test
    void attaching_to_a_turn_that_ended_returns_it_at_once() {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        model.answer(TurnMessage.assistant("Hello."));
        Turn ended = runtime.run(TurnRequest.text(session.id(), "Hi"));

        Turn attached = stood(ended.id(), event -> { });

        assertThat(attached.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(attached.id()).isEqualTo(ended.id());
    }

    // ── steering ───────────────────────────────────────────────────────────

    @Test
    void a_steering_message_is_taken_up_after_the_tool_calls_and_the_model_reads_it_next() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        List<SessionEvent> heard = heard(session);
        Turn turn = queued(session.id(), "Compare the vendors.");
        model.nextRequest();

        assertThat(runtime.steer(turn.id(), said("Skip vendor C, they went out of business.")))
                .isEqualTo(Steering.ACCEPTED);
        model.answer(calls("lookup"));

        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.userTexts())
                .containsExactly("Compare the vendors.", "Skip vendor C, they went out of business.");
        assertThat(next.messages().getLast().text()).isEqualTo("Skip vendor C, they went out of business.");
        assertThat(next.messages().get(next.messages().size() - 2).type()).isEqualTo(TurnMessage.Type.TOOL_RESULT);

        model.answer(TurnMessage.assistant("A and B compared."));
        assertThat(stood(turn.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(heard).filteredOn(event -> event.is(EventType.STEERED))
                .extracting(event -> event.as(EventType.STEERED).orElseThrow().text())
                .containsExactly("Skip vendor C, they went out of business.");
        // Told right after the message it became was written, which carries the id it waited under.
        int steered = indexOf(heard, EventType.STEERED);
        SessionStreamEvent.Steered told = heard.get(steered).as(EventType.STEERED).orElseThrow();
        assertThat(heard.get(steered - 1).as(EventType.MESSAGE_WRITTEN).orElseThrow().message().id())
                .isEqualTo(told.messageId());
    }

    @Test
    void a_steering_message_with_an_image_reaches_the_model_in_the_running_turn() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn turn = queued(session.id(), "Compare the vendors.");
        model.nextRequest();
        ContentPart.Image chart = ContentPart.Image.of(new byte[]{1, 2, 3}, "image/png");

        assertThat(runtime.steer(turn.id(), List.of(ContentPart.text("Use this chart."), chart)))
                .isEqualTo(Steering.ACCEPTED);
        model.answer(calls("lookup"));

        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.messages().getLast().content()).containsExactly(ContentPart.text("Use this chart."), chart);
        model.answer(TurnMessage.assistant("Compared with the chart."));
        assertThat(stood(turn.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void a_listener_of_run_async_steers_the_turn_it_hears_and_the_turn_reads_the_message_before_it_ends()
            throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        CountDownLatch steered = new CountDownLatch(1);
        List<Steering> accepted = new CopyOnWriteArrayList<>();
        CompletableFuture<Turn> started = new CompletableFuture<>();
        // The listener is told on the session stream's thread, and names the turn by the event it hears.
        runtime.runAsync(TurnRequest.text(session.id(), "Compare the vendors."), new TurnListener() {
            @Override
            public void event(SessionEvent event) {
                if (event.event() instanceof TurnStreamEvent.ToolCallResult) {
                    accepted.add(runtime.steer(event.turnId().orElseThrow(), said("Skip vendor C.")));
                    steered.countDown();
                }
            }

            @Override
            public void ended(Turn turn) {
                started.complete(turn);
            }
        });
        model.nextRequest();
        model.answer(calls("lookup"));
        assertThat(steered.await(10, TimeUnit.SECONDS)).as("the listener steered without blocking").isTrue();

        // Read in the round after the tool, or — where the model was asked before the listener heard
        // of the result — in one more round: the turn does not end while a steering message waits.
        ScriptedModel.Request next = model.nextRequest();
        while (!next.userTexts().contains("Skip vendor C.")) {
            model.answer(TurnMessage.assistant("A, B and C."));
            next = model.nextRequest();
        }
        model.answer(TurnMessage.assistant("A and B."));

        Turn ended = started.get(10, TimeUnit.SECONDS);
        assertThat(accepted).containsExactly(Steering.ACCEPTED);
        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.messages(ended.sessionId(), ended.id())).filteredOn(m -> m.type() == TurnMessage.Type.USER)
                .extracting(TurnMessage::text).containsExactly("Compare the vendors.", "Skip vendor C.");
    }

    @Test
    void the_messages_of_a_session_are_those_of_all_its_turns_in_order() {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        model.answer(TurnMessage.assistant("Hello."));
        runtime.run(TurnRequest.text(session.id(), "Hi"));
        model.answer(calls("lookup"));
        model.answer(TurnMessage.assistant("A, B and C."));
        runtime.run(TurnRequest.text(session.id(), "Which vendors are there?"));

        assertThat(runtime.getMessages(session.id())).extracting(TurnMessage::type, TurnMessage::text).containsExactly(
                tuple(TurnMessage.Type.USER, "Hi"),
                tuple(TurnMessage.Type.ASSISTANT, "Hello."),
                tuple(TurnMessage.Type.USER, "Which vendors are there?"),
                tuple(TurnMessage.Type.TOOL_CALL, ""),
                tuple(TurnMessage.Type.TOOL_DISPATCHED, ""),
                tuple(TurnMessage.Type.TOOL_RESULT, "vendors A, B, C"),
                tuple(TurnMessage.Type.ASSISTANT, "A, B and C."));
    }

    @Test
    void a_steering_message_said_while_a_tool_runs_is_taken_up_once_the_tool_is_done() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn turn = queued(session.id(), "Take your time.");
        model.nextRequest();
        model.answer(calls("slow"));
        assertThat(slowToolStarted.await(10, TimeUnit.SECONDS)).isTrue();

        assertThat(runtime.steer(turn.id(), said("Hurry up."))).isEqualTo(Steering.ACCEPTED);
        assertThat(model.isAskedWithin(Duration.ofMillis(500))).isFalse();
        slowToolMayEnd.countDown();

        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.userTexts()).containsExactly("Take your time.", "Hurry up.");
        assertThat(next.messages().get(next.messages().size() - 2).text()).isEqualTo("slow result");
        model.answer(TurnMessage.assistant("Done."));
        assertThat(stood(turn.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void two_steering_messages_are_both_taken_up_once_and_in_order() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn turn = queued(session.id(), "Compare the vendors.");
        model.nextRequest();

        runtime.steer(turn.id(), said("Skip vendor C."));
        runtime.steer(turn.id(), said("And keep it short."));
        model.answer(TurnMessage.assistant("A long comparison."));

        // The answer came while both waited: the turn goes on instead of ending.
        assertThat(model.nextRequest().userTexts())
                .containsExactly("Compare the vendors.", "Skip vendor C.", "And keep it short.");
        model.answer(TurnMessage.assistant("A and B."));
        Turn ended = stood(turn.id(), event -> { });

        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("A and B.");
        assertThat(turnService.messages(turn.sessionId(), turn.id())).filteredOn(m -> m.type() == TurnMessage.Type.USER)
                .extracting(TurnMessage::text)
                .containsExactly("Compare the vendors.", "Skip vendor C.", "And keep it short.");
        assertThat(turnService.waitingMessages(session.id())).isEmpty();
    }

    @Test
    void a_turn_that_has_ended_takes_no_steering_message() {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        model.answer(TurnMessage.assistant("Hello."));
        Turn ended = runtime.run(TurnRequest.text(session.id(), "Hi"));

        assertThat(runtime.steer(ended.id(), said("Too late."))).isEqualTo(Steering.TURN_NOT_RUNNING);
        assertThat(turnService.waitingMessages(session.id())).isEmpty();
    }

    @Test
    void a_steering_message_for_a_turn_that_waits_for_approval_is_taken_up_after_the_resume() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        model.answer(calls("bash"));
        Turn waiting = runtime.run(TurnRequest.text(session.id(), "Clean up."));
        model.nextRequest();

        assertThat(runtime.steer(waiting.id(), said("Keep the logs."))).isEqualTo(Steering.ACCEPTED);

        // It answers nothing: the turn still asks, and the model is not asked.
        assertThat(model.isAskedWithin(Duration.ofMillis(500))).isFalse();
        assertThat(turnService.unfinishedTurn(session.id())).hasValueSatisfying(turn ->
                assertThat(turn.interruptions()).isEqualTo(waiting.interruptions()));
        assertThat(turnService.waitingMessages(session.id())).singleElement().satisfies(message -> {
            assertThat(message.kind()).isEqualTo(WaitingMessage.Kind.STEERING);
            assertThat(message.text()).isEqualTo("Keep the logs.");
            assertThat(message.turnId()).isEqualTo(waiting.id());
        });

        model.answer(TurnMessage.assistant("Cleaned up, logs kept."));
        Turn ended = runtime.answer(waiting.id(), InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(model.nextRequest().userTexts()).containsExactly("Clean up.", "Keep the logs.");
    }

    // ── follow-ups ─────────────────────────────────────────────────────────

    @Test
    void a_follow_up_runs_after_the_running_turn_and_reads_its_answer() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn first = queued(session.id(), "Compare the vendors.");
        model.nextRequest();

        Turn followUp = queued(session.id(), "Then summarise it in three lines.");

        assertThat(followUp.status()).isEqualTo(TurnStatus.QUEUED);
        assertThat(turnService.waitingMessages(session.id())).singleElement().satisfies(message -> {
            assertThat(message.kind()).isEqualTo(WaitingMessage.Kind.FOLLOW_UP);
            assertThat(message.id()).isEqualTo(followUp.id().value());
            assertThat(message.text()).isEqualTo("Then summarise it in three lines.");
        });
        assertThat(model.isAskedWithin(Duration.ofMillis(500))).isFalse();

        model.answer(TurnMessage.assistant("A is cheaper than B."));
        ScriptedModel.Request next = model.nextRequest();
        assertThat(next.messages()).extracting(TurnMessage::text)
                .containsSubsequence("A is cheaper than B.", "Then summarise it in three lines.");
        assertThat(stood(first.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);

        model.answer(TurnMessage.assistant("A wins."));
        assertThat(stood(followUp.id(), event -> { }).outcome().orElseThrow().text()).isEqualTo("A wins.");
    }

    @Test
    void a_follow_up_with_no_turn_running_starts_at_once() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));

        Turn followUp = queued(session.id(), "Hi");

        assertThat(model.nextRequest().userTexts()).containsExactly("Hi");
        model.answer(TurnMessage.assistant("Hello."));
        assertThat(stood(followUp.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void what_waits_is_withdrawn_before_it_is_taken_up_and_leaves_no_trace() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn first = queued(session.id(), "Compare the vendors.");
        model.nextRequest();
        runtime.steer(first.id(), said("Skip vendor C."));
        Turn followUp = queued(session.id(), "Then summarise it.");
        Turn afterIt = queued(session.id(), "And translate it.");
        String steering = turnService.waitingMessages(session.id()).getFirst().id();

        assertThat(turnService.withdraw(session.id(), steering)).isTrue();
        assertThat(turnService.withdraw(session.id(), followUp.id().value())).isTrue();
        assertThat(turnService.withdraw(session.id(), steering)).isFalse();

        assertThat(turnService.waitingMessages(session.id())).extracting(WaitingMessage::text)
                .containsExactly("And translate it.");
        // The turn under way is still the first: the one withdrawn behind it does not stand for it.
        assertThat(turnService.unfinishedTurn(session.id())).hasValueSatisfying(turn ->
                assertThat(turn.id()).isEqualTo(first.id()));
        assertThat(model.isAskedWithin(Duration.ofMillis(500))).isFalse();

        model.answer(TurnMessage.assistant("A and B."));
        assertThat(model.nextRequest().userTexts()).containsExactly("Compare the vendors.", "And translate it.");
        model.answer(TurnMessage.assistant("A und B."));
        assertThat(stood(afterIt.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.find(followUp.id())).hasValueSatisfying(turn ->
                assertThat(turn.status()).isEqualTo(TurnStatus.CANCELLED));
        assertThat(turnService.messages(followUp.sessionId(), followUp.id())).isEmpty();
    }

    @Test
    void a_follow_up_that_has_started_is_not_withdrawn() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn followUp = queued(session.id(), "Hi");
        model.nextRequest();

        assertThat(turnService.withdraw(session.id(), followUp.id().value())).isFalse();

        model.answer(TurnMessage.assistant("Hello."));
        assertThat(stood(followUp.id(), event -> { }).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void withdrawing_everything_takes_back_steering_and_follow_ups_but_not_the_running_turn() throws Exception {
        Session session = runtime.open(SessionSpec.of(ASSISTANT));
        Turn first = queued(session.id(), "Compare the vendors.");
        model.nextRequest();
        runtime.steer(first.id(), said("Skip vendor C."));
        queued(session.id(), "Then summarise it.");

        assertThat(turnService.withdrawAll(session.id())).isEqualTo(2);

        assertThat(turnService.waitingMessages(session.id())).isEmpty();
        model.answer(TurnMessage.assistant("A, B and C."));
        assertThat(stood(first.id(), event -> { }).outcome().orElseThrow().text()).isEqualTo("A, B and C.");
        assertThat(model.isAskedWithin(Duration.ofMillis(500))).isFalse();
    }

    private static int indexOf(List<SessionEvent> events, EventType<?> type) {
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).is(type)) {
                return i;
            }
        }
        throw new AssertionError("No event " + type.kind());
    }

    /** Queues the message as the session's next turn and returns it as it stands then. */
    private Turn queued(ai.mindconnect.agent.SessionId sessionId, String message) {
        return turnService.find(turnService.submit(
                ai.mindconnect.agent.session.domain.TurnRequest.text(sessionId, message))).orElseThrow();
    }

    /** Follows the turn to its standstill. */
    private Turn stood(ai.mindconnect.agent.loop.domain.TurnId turnId,
                       ai.mindconnect.agent.session.port.in.SessionEventListener listener) {
        return turnService.follow(turnId, listener).standstill().join();
    }
}
