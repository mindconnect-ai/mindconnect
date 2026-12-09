package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.taskqueue.TaskQueue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Every stop of a turn is told once, after everything the turn said before it, and only once
 * the turn stands as the event says: whoever hears it and asks finds the turn stopped.
 */
@Timeout(20)
class TurnStopEventTest {

    private static final List<String> STOP = List.of("done", "error", "cancelled", "waiting");
    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();

    /** The model's next steps: an answer, one a supplier gives when the test lets it, or a failure to throw. */
    private final Deque<Object> script = new ArrayDeque<>();
    private final AtomicBoolean toolsBroken = new AtomicBoolean();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    /** The session's events, each with how its turn stood when the event was heard. */
    private final List<TurnEvent> heard = new CopyOnWriteArrayList<>();
    private final List<TurnStatus> statusAtStop = new CopyOnWriteArrayList<>();
    private TurnService turns;
    private Session session;

    @BeforeEach
    void assemble_the_engine() {
        ModelGateway model = new ModelGateway() {
            @Override
            public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request,
                                              TurnEventListener events, BooleanSupplier cancelRequested) {
                Object next = script.isEmpty() ? TurnMessage.assistant("Untitled") : script.pop();
                if (next instanceof RuntimeException failure) {
                    throw failure;
                }
                if (next instanceof Supplier<?> held) {
                    next = held.get();
                }
                return LlmAnswer.of(List.of((TurnMessage) next), Usage.of(10, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };
        registry.install(plugin("host", into -> {
            into.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("test")));
            into.provide(PromptRenderer.class, () -> (template, variables) -> template);
            into.provide(ModelGateway.class, () -> model);
        }));
        registry.install(new JacksonPlugin());
        registry.install(new SessionPlugin());
        registry.provide(TaskQueue.class, () -> queue);
        registry.install(new TaskQueuePlugin());
        registry.install(new PermissionPlugin());
        Tool bash = new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("bash", "Runs bash.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("ran bash");
            }
        };
        registry.contribute(SessionToolResolver.class, (agent, asked) -> {
            if (toolsBroken.get()) {
                throw new IllegalStateException("the tools cannot be read");
            }
            return ToolResolver.of(List.of(bash));
        });
        registry.contribute(PermissionRuleSource.class, any -> List.of(new PermissionRule("bash", PermissionEffect.ASK)));
        registry.start();
        registry.startWork();
        turns = registry.get(TurnService.class);
        SessionService sessions = registry.get(SessionService.class);
        session = sessions.open(SessionSpec.of(UserId.of("ada"), AGENT));
        sessions.listen(session.id(), SessionRecording.ofEvents(event -> {
            if (STOP.contains(event.kind())) {
                statusAtStop.add(turns.findTurn(event.turnId().orElseThrow()).orElseThrow().status());
            }
            heard.add(event);
        }));
    }

    @AfterEach
    void stop() {
        queue.close();
        registry.close();
    }

    @Test
    void a_turn_that_answers_is_done_once_after_all_it_said_and_is_completed_when_that_is_heard()
            throws InterruptedException {
        script.add(TurnMessage.assistant("Hello."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);

        assertThat(stopsOf(turnId, 1)).containsExactly("done");
        assertThat(statusAtStop).containsExactly(TurnStatus.COMPLETED);
        assertThat(lastKindOf(turnId)).isEqualTo("done");
    }

    @Test
    void a_stop_carries_the_turn_as_it_ended_which_a_listener_reads_without_asking_the_turn_service()
            throws InterruptedException {
        script.add(TurnMessage.assistant("Hello."));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);
        stopsOf(turnId, 1);

        assertThat(heard).filteredOn(TurnEvent::endsTurn).singleElement()
                .satisfies(done -> assertThat(done.stopOf(turnId)).hasValueSatisfying(turn -> {
                    assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
                    assertThat(turn.text()).isEqualTo("Hello.");
                }));
        assertThat(heard).filteredOn(event -> !event.endsTurn())
                .allSatisfy(event -> assertThat(event.stopOf(turnId)).isEmpty());
    }

    @Test
    void a_wait_carries_the_turn_with_what_it_asks_and_what_it_used_so_far() throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        stopsOf(turnId, 1);

        assertThat(heard).filteredOn(event -> event.is(EventType.WAITING)).singleElement()
                .satisfies(waiting -> assertThat(waiting.stopOf(turnId)).hasValueSatisfying(turn -> {
                    assertThat(turn.waitsForAnswer()).isTrue();
                    assertThat(turn.outcome()).hasValueSatisfying(outcome -> {
                        assertThat(outcome.interruptions()).hasSize(1);
                        assertThat(outcome.rounds()).isEqualTo(1);
                    });
                }));
    }

    @Test
    void a_turn_whose_model_fails_breaks_off_once_and_is_failed_when_that_is_heard() throws InterruptedException {
        script.add(new IllegalStateException("the model is down"));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);

        assertThat(stopsOf(turnId, 1)).containsExactly("error");
        assertThat(statusAtStop).containsExactly(TurnStatus.FAILED);
        assertThat(lastKindOf(turnId)).isEqualTo("error");
    }

    @Test
    void a_turn_whose_model_is_rate_limited_fails_with_that_kind_and_tells_it_beside_the_error_it_always_kept()
            throws InterruptedException {
        script.add(new TurnFailedException(
                new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)"), null));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);

        assertThat(stopsOf(turnId, 1)).containsExactly("error");
        assertThat(turns.findTurn(turnId).orElseThrow().failure())
                .contains(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)"));
        assertThat(heard).filteredOn(event -> event.is(EventType.FAILED)).singleElement()
                .satisfies(event -> {
                    // The shape it always had, the kind one key more, and the turn it carries.
                    assertThat(event.details()).containsOnlyKeys("status", "message", "failureKind", "stoppedTurns")
                            .containsAllEntriesOf(Map.of("status", "FAILED",
                                    "message", "OpenAI rate limit (HTTP 429)", "failureKind", "RATE_LIMITED"));
                    assertThat(event.event()).isEqualTo(new SessionStreamEvent.Failed(
                            new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "OpenAI rate limit (HTTP 429)")));
                });
    }

    @Test
    void a_failure_nobody_tells_apart_is_of_the_other_kind() throws InterruptedException {
        script.add(new IllegalStateException("the model is down"));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);

        stopsOf(turnId, 1);
        assertThat(turns.findTurn(turnId).orElseThrow().failure())
                .contains(new TurnFailure(TurnFailure.Kind.OTHER, "the model is down"));
    }

    @Test
    void a_turn_that_fails_before_its_loop_starts_is_told_to_have_broken_off() throws InterruptedException {
        toolsBroken.set(true);

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);

        assertThat(stopsOf(turnId, 1)).containsExactly("error");
        assertThat(statusAtStop).containsExactly(TurnStatus.FAILED);
    }

    @Test
    void a_turn_that_asks_waits_once_after_its_question_and_is_interrupted_when_that_is_heard()
            throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);

        assertThat(stopsOf(turnId, 1)).containsExactly("waiting");
        assertThat(statusAtStop).containsExactly(TurnStatus.INTERRUPTED);
        assertThat(kindsOf(turnId)).containsSubsequence("approval_requested", "waiting");
        assertThat(lastKindOf(turnId)).isEqualTo("waiting");
    }

    @Test
    void a_turn_resumed_after_waiting_is_done_once_and_has_waited_once() throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        stopsOf(turnId, 1);

        turns.submitResume(turnId, List.of(InterruptionAnswer.approve(
                turns.findTurn(turnId).orElseThrow().interruptions().get(0).id())));

        assertThat(stopsOf(turnId, 2)).containsExactly("waiting", "done");
        assertThat(statusAtStop).containsExactly(TurnStatus.INTERRUPTED, TurnStatus.COMPLETED);
        assertThat(kindsOf(turnId)).containsSubsequence("waiting", "resumed", "tool_call_result", "done");
        assertThat(lastKindOf(turnId)).isEqualTo("done");
    }

    @Test
    void a_waiting_turn_that_is_cancelled_breaks_off_once_as_cancelled() throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        stopsOf(turnId, 1);

        turns.cancel(turnId);

        assertThat(stopsOf(turnId, 2)).containsExactly("waiting", "cancelled");
        assertThat(statusAtStop).containsExactly(TurnStatus.INTERRUPTED, TurnStatus.CANCELLED);
        // Told under a kind of its own, with the status CANCELLED it was always kept with.
        assertThat(heard).filteredOn(event -> event.is(EventType.CANCELLED)).singleElement()
                .satisfies(event -> {
                    assertThat(event.details()).containsOnlyKeys("status", "message", "stoppedTurns")
                            .containsEntry("status", "CANCELLED");
                    assertThat(event.event()).isInstanceOf(SessionStreamEvent.Cancelled.class);
                });
    }

    @Test
    void a_turn_cancelled_while_the_model_answers_ends_itself_and_is_told_as_cancelled_all_the_same()
            throws InterruptedException {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch stopRequested = new CountDownLatch(1);
        script.add((Supplier<TurnMessage>) () -> {
            asked.countDown();
            try {
                stopRequested.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return TurnMessage.assistant("Half an answer.");
        });
        TurnId turnId = turns.submit(TurnRequest.text(session.id(), "Hi"), TurnListener.NOBODY);
        asked.await();

        turns.cancel(turnId);
        stopRequested.countDown();

        assertThat(stopsOf(turnId, 1)).containsExactly("cancelled");
        // The loop ended the turn itself, so it has an outcome: its end reads no differently for that.
        assertThat(turns.findTurn(turnId).orElseThrow().outcome()).isPresent();
        assertThat(heard).filteredOn(TurnEvent::endsTurn).singleElement()
                .satisfies(event -> assertThat(event.event())
                        .isEqualTo(new SessionStreamEvent.Cancelled("The turn was cancelled")));
    }

    @Test
    void a_turn_cancelled_while_it_stands_in_line_breaks_off_once_as_cancelled() throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        TurnId first = turns.submit(TurnRequest.text(session.id(), "Run it"), TurnListener.NOBODY);
        stopsOf(first, 1);
        TurnId second = turns.submit(TurnRequest.text(session.id(), "And then?"), TurnListener.NOBODY);

        turns.cancel(second);

        assertThat(stopsOf(second, 1)).containsExactly("cancelled");
        assertThat(turns.findTurn(second).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
    }

    /**
     * The stop events of the turn once it has stopped {@code count} times, and a moment after,
     * so that a second event for one stop would be among them.
     */
    private List<String> stopsOf(TurnId turnId, int count) throws InterruptedException {
        while (kindsOf(turnId).stream().filter(STOP::contains).count() < count) {
            Thread.sleep(10);
        }
        Thread.sleep(300);
        return kindsOf(turnId).stream().filter(STOP::contains).toList();
    }

    private List<String> kindsOf(TurnId turnId) {
        return heard.stream().filter(event -> event.turnId().filter(turnId::equals).isPresent()).map(TurnEvent::kind).toList();
    }

    private String lastKindOf(TurnId turnId) {
        List<String> kinds = kindsOf(turnId);
        return kinds.get(kinds.size() - 1);
    }

    private static Plugin plugin(String name, Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void install(PluginRegistry into) {
                install.accept(into);
            }
        };
    }
}
