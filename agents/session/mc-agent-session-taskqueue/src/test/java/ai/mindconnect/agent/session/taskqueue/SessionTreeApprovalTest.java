package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptPlugin;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.ApprovalRequested;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A session's events include the approvals of every session beneath it: a sub-agent's request
 * reaches the lead's stream with the turn to resume, {@code openInterruptions} lists what waits
 * in the whole tree, and an approval nobody answers is rejected once its time limit has passed.
 * A call's request is told when the call asks, whatever the calls beside it still do.
 */
class SessionTreeApprovalTest {

    /** Each agent answers from a script of its own, so that lead and sub-agent may ask in any order. */
    private static final class ScriptedGateway implements ModelGateway {
        private final Map<String, Deque<TurnMessage>> scripts = new ConcurrentHashMap<>();
        private final List<LlmPrompt> requests = new CopyOnWriteArrayList<>();

        void add(String instructions, TurnMessage answer) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).add(answer);
        }

        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            requests.add(request);
            Deque<TurnMessage> script = scripts.entrySet().stream()
                    .filter(entry -> request.instructions().startsWith(entry.getKey()))
                    .map(Map.Entry::getValue).findFirst().orElse(new ArrayDeque<>());
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Untitled") : script.pop()),
                    Usage.of(100, 10));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final String LEADS = "You delegate.";
    private static final String OPERATES = "You operate.";
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions(OPERATES)
            .withToolBindings(ToolBinding.allOf("bash"))
            .withMaxRounds(5);
    private static final AgentDefinition BOSS = AgentDefinition.of("boss", "any")
            .withDescription("Delegates.")
            .withInstructions(LEADS)
            .withToolBindings(ToolBinding.allOf("bash", "pause", "hold"))
            .withMaxRounds(5)
            .withSubAgents(List.of("operator"));
    private static final String REPORT_START = "[sub-agent session operator-1]";

    private final ScriptedGateway model = new ScriptedGateway();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final List<StreamEvent> heard = new CopyOnWriteArrayList<>();
    private final AtomicBoolean paused = new AtomicBoolean();
    private final AtomicInteger bashRuns = new AtomicInteger();
    /** Keeps the {@code hold} tool running until a test lets it go. */
    private final CountDownLatch held = new CountDownLatch(1);
    /** While set, a call of the lead's turn is ruled on only once that turn is parked on its calls. */
    private final AtomicBoolean askOnceParked = new AtomicBoolean();
    private SessionRecording recording;
    private SessionService sessions;
    private TurnService turns;
    private Session lead;

    private void assemble(Duration approvalTimeLimit) {
        registry.install(new Plugin() {
            @Override
            public String name() {
                return "namespace-fixed";
            }

            @Override
            public void install(PluginRegistry into) {
                into.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")));
                into.provide(ModelGateway.class, () -> model);
            }
        });
        registry.install(new JacksonPlugin());
        registry.install(new SessionPlugin());
        registry.install(new PebblePromptPlugin());
        registry.provide(TaskQueue.class, () -> queue);
        registry.install(new TaskQueuePlugin());
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(BOSS, OPERATOR)));
        registry.contribute(SessionToolResolver.class, SessionToolResolver.of(ToolResolver.of(List.of(bash(), pause(), hold()))));
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        registry.contribute(PermissionRuleSource.class, any -> {
            awaitLeadParked();
            return List.of(new PermissionRule("bash", PermissionEffect.ASK));
        });
        registry.set(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit);
        registry.start();
        registry.startWork();
        sessions = registry.get(SessionService.class);
        turns = registry.get(TurnService.class);
        lead = sessions.createSession(SessionSpec.of(UserId.of("ada"), BOSS));
        recording = SessionRecording.ofEvents(event -> heard.add(event.event()));
        sessions.listen(lead.id(), recording);
    }

    @AfterEach
    void stop() {
        held.countDown();
        queue.close();
        registry.close();
    }

    @Test
    void a_background_sub_agents_request_is_heard_on_the_lead_and_answered_with_its_ids() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        startBackgroundOperator();

        ApprovalRequested request = awaitRequest();
        Session child = registry.get(ChildSessionFactory.class).subAgentSession("operator-1", lead);
        assertThat(request.turnId()).isEqualTo(turns.findUnfinishedTurn(child.id()).orElseThrow().id());
        assertThat(request.originSessionId()).isEqualTo(child.id());
        assertThat(request.interruptionId()).isEqualTo("b1");
        assertThat(turns.getOpenInterruptions(lead.id())).singleElement().satisfies(open -> {
            assertThat(open.turnId()).isEqualTo(request.turnId());
            assertThat(open.id()).isEqualTo("b1");
        });

        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        turns.submitResume(request.turnId(), List.of(InterruptionAnswer.approve(request.interruptionId())));

        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.APPROVED);
        assertThat(turns.getOpenInterruptions(lead.id())).isEmpty();
        awaitReportAtLead("Ran it.");
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).hasSize(1);
    }

    @Test
    void a_waiting_sub_agents_request_is_listed_once_though_its_callers_turn_shows_it_too() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.")));
        model.add(OPERATES, call("b1", "bash", Map.of()));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);
        ApprovalRequested request = awaitRequest();
        await(() -> turns.findTurn(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);

        assertThat(turns.findTurn(leadTurn).orElseThrow().interruptions()).hasSize(1);
        List<Interruption> open = turns.getOpenInterruptions(lead.id());
        assertThat(open).singleElement().extracting(Interruption::turnId).isEqualTo(request.turnId());
    }

    @Test
    void an_approval_nobody_answers_is_rejected_when_its_time_limit_passes() throws InterruptedException {
        assemble(Duration.ofMillis(300));
        startBackgroundOperator();
        ApprovalRequested request = awaitRequest();
        model.add(LEADS, TurnMessage.assistant("The operator could not run it."));

        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.TIMED_OUT);
        Turn background = awaitEnd(request.turnId());
        assertThat(background.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turns.getMessages(background.sessionId(), background.id()))
                .filteredOn(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .singleElement().extracting(TurnMessage::text).asString()
                .contains("Nobody answered the approval request within 300 milliseconds");
        awaitReportAtLead("Ran it.");
        assertThat(turns.getOpenInterruptions(lead.id())).isEmpty();

        // An answer that comes after the time limit finds the call answered: it is passed over.
        assertThatCode(() -> turns.submitResume(request.turnId(),
                List.of(InterruptionAnswer.approve(request.interruptionId())))).doesNotThrowAnyException();
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).hasSize(1);
    }

    @Test
    void a_time_limit_of_zero_rejects_at_once() throws InterruptedException {
        assemble(Duration.ZERO);
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Nobody let me."));

        Turn ended = awaitEnd(turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turns.getMessages(ended.sessionId(), ended.id()))
                .filteredOn(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .singleElement().extracting(TurnMessage::text).asString()
                .contains("did not approve", "Nobody answers approval requests here");
        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.TIMED_OUT);
    }

    @Test
    void an_answered_approval_leaves_no_time_limit_waiting() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Ran it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        awaitRequest();
        await(() -> timeLimit(leadTurn, "c1").isPresent());
        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve("c1")));
        awaitEnd(leadTurn);

        assertThat(timeLimit(leadTurn, "c1")).get()
                .extracting(TaskRecord::status).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void a_turn_cancelled_while_it_asks_leaves_no_time_limit_waiting() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, call("c1", "bash", Map.of()));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        awaitRequest();
        await(() -> timeLimit(leadTurn, "c1").isPresent());
        turns.cancel(leadTurn);
        awaitEnd(leadTurn);

        await(() -> timeLimit(leadTurn, "c1").orElseThrow().status()
                == TaskStatus.CANCELLED);
    }

    /**
     * Without a limit nothing is queued to reject the approval — not even a task due far ahead —
     * and the turn waits until it is answered.
     */
    @Test
    void with_no_time_limit_no_limit_task_is_queued_and_the_approval_waits_for_its_answer() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Ran it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        awaitRequest();
        await(() -> turns.findTurn(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        Thread.sleep(200);

        assertThat(timeLimit(leadTurn, "c1")).isEmpty();
        assertThat(turns.findTurn(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve("c1")));
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Ran it.");
        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.APPROVED);
    }

    @Test
    void a_request_is_told_once_though_another_call_ends_beside_it() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "pause", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        ApprovalRequested request = awaitRequest();
        await(paused::get);
        // The pause has ended and written its result; the call that asks is all the turn still waits for.
        await(() -> queue.children(leadTurn.value()).stream().filter(child -> !child.status().terminal()).count() == 1
                && turns.findTurn(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        Thread.sleep(200);
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);

        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve(request.interruptionId())));
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Both done.");
    }

    @Test
    void a_call_that_asks_beside_a_working_sub_agent_is_told_and_answered_while_the_sub_agent_goes_on()
            throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "run_agent", Map.of("name", "operator", "message", "Run it.")))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        askOnceParked.set(true);

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run it, and have it run."), TurnListener.NOBODY);

        // The lead's own request is told though the sub-agent beside it has not ended: it asks too.
        await(() -> requested().containsAll(List.of("c1", "b1")));
        askOnceParked.set(false);
        // The turn reads as interrupted once nothing of it works any more, a moment after it lists the questions.
        await(() -> openAt(leadTurn).equals(List.of("c1", "b1"))
                && turns.findTurn(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        assertThat(turns.findTurn(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        assertThat(turns.getOpenInterruptions(lead.id())).extracting(Interruption::id).containsExactly("c1", "b1");
        assertThat(turns.getSessionStatus(lead.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        await(() -> recording.waits.stream().anyMatch(waiting -> waiting.id().equals(leadTurn)
                && waiting.interruptions().stream().anyMatch(open -> open.id().equals("c1"))));

        // Answered while the sub-agent still waits for its own answer, the call runs.
        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve("c1")));
        await(() -> bashRuns.get() == 1);
        // c1 is answered and off the list while its call still runs: the turn waits until the call has ended.
        await(() -> openAt(leadTurn).equals(List.of("b1"))
                && turns.findTurn(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        assertThat(turns.findTurn(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        assertThat(openAt(leadTurn)).containsExactly("b1");

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("b1")));
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Both done.");
        assertThat(bashRuns).hasValue(2);
        assertThat(requested()).containsExactlyInAnyOrder("c1", "b1");
    }

    @Test
    void a_call_answered_while_the_call_beside_it_still_runs_runs_and_the_turn_goes_on_once_both_are_done()
            throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        askOnceParked.set(true);

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);

        assertThat(awaitRequest().interruptionId()).isEqualTo("c1");
        askOnceParked.set(false);
        await(() -> openAt(leadTurn).equals(List.of("c1")));
        // The call beside it still runs, and the question shows at once.
        assertThat(turns.getSessionStatus(lead.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        await(() -> timeLimit(leadTurn, "c1").isPresent());

        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve("c1")));
        await(() -> bashRuns.get() == 1);
        assertThat(turns.findTurn(leadTurn).orElseThrow().status().isFinal()).as("the other call still runs").isFalse();
        assertThat(turns.getOpenInterruptions(lead.id())).isEmpty();
        // Answered while the call beside it still runs: the session is busy again.
        assertThat(turns.getSessionStatus(lead.id())).isEqualTo(SessionStatus.BUSY);

        held.countDown();
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Both done.");
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);
    }

    @Test
    void a_turn_stopped_while_it_asks_beside_a_running_call_ends_with_all_of_its_calls() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        askOnceParked.set(true);

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        awaitRequest();
        await(() -> openAt(leadTurn).equals(List.of("c1")));

        turns.cancel(leadTurn);

        assertThat(awaitEnd(leadTurn).status()).isEqualTo(TurnStatus.CANCELLED);
        await(() -> queue.children(leadTurn.value()).stream().allMatch(child -> child.status().terminal()));
        assertThat(turns.getOpenInterruptions(lead.id())).isEmpty();
        assertThat(bashRuns).hasValue(0);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The ids of the approvals requested so far, as heard on the lead. */
    private List<String> requested() {
        return heard.stream().filter(ApprovalRequested.class::isInstance).map(ApprovalRequested.class::cast)
                .map(ApprovalRequested::interruptionId).toList();
    }

    private List<String> openAt(TurnId turnId) {
        return turns.findTurn(turnId).orElseThrow().interruptions().stream().map(Interruption::id).toList();
    }

    /**
     * Holds a ruling on a call of the lead's turn back until that turn is parked on its calls: the
     * call then asks after its turn has looked at it for the last time before it parked.
     */
    private void awaitLeadParked() {
        long deadline = System.currentTimeMillis() + 3_000;
        while (askOnceParked.get() && System.currentTimeMillis() < deadline
                && turns.findUnfinishedTurn(lead.id()).map(turn -> queue.get(turn.id().value()).orElseThrow())
                        .filter(task -> !queue.children(task.id()).isEmpty() && task.status() != TaskStatus.SUSPENDED)
                        .isPresent()) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void startBackgroundOperator() throws InterruptedException {
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        Turn started = awaitEnd(turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY));
        assertThat(started.interruptions()).isEmpty();
    }

    private ApprovalRequested awaitRequest() throws InterruptedException {
        await(() -> heard.stream().anyMatch(ApprovalRequested.class::isInstance));
        return heard.stream().filter(ApprovalRequested.class::isInstance).map(ApprovalRequested.class::cast)
                .findFirst().orElseThrow();
    }

    private ApprovalResolved awaitResolved() throws InterruptedException {
        await(() -> heard.stream().anyMatch(ApprovalResolved.class::isInstance));
        return heard.stream().filter(ApprovalResolved.class::isInstance).map(ApprovalResolved.class::cast)
                .findFirst().orElseThrow();
    }

    /** The background turn's report reaches the lead, as a turn of its own that the model reads. */
    private void awaitReportAtLead(String answer) throws InterruptedException {
        await(() -> model.requests.stream().anyMatch(request -> request.instructions().startsWith(LEADS)
                && request.history().getLast().text().equals(REPORT_START + "\n\n" + answer)));
    }

    private Turn awaitEnd(TurnId turnId) throws InterruptedException {
        await(() -> turns.findTurn(turnId).orElseThrow().status().isFinal());
        return turns.findTurn(turnId).orElseThrow();
    }

    /** The task of the time limit of what the call asked last; empty where it asked nothing or has no limit. */
    private Optional<TaskRecord> timeLimit(TurnId turnId, String callId) {
        return TurnHistory.lastInterruption(turns.getMessages(lead.id(), turnId), callId)
                .flatMap(question -> queue.get("approval-time-limit/" + question.id()));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }

    private Tool bash() {
        return tool("bash", () -> {
            bashRuns.incrementAndGet();
            return "ran bash";
        });
    }

    private Tool hold() {
        return tool("hold", () -> {
            try {
                held.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "held";
        });
    }

    private Tool pause() {
        return tool("pause", () -> {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            paused.set(true);
            return "paused";
        });
    }

    private static Tool tool(String name, java.util.function.Supplier<String> result) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "A tool.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(result.get());
            }
        };
    }
}
