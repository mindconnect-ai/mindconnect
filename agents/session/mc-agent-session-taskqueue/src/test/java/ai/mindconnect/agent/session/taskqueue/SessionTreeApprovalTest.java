package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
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
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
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
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A session's events include the approvals of every session beneath it: a sub-agent's request
 * reaches the lead's stream with the turn to resume, {@code openInterruptions} lists what waits
 * in the whole tree, and an approval nobody answers is rejected once its time limit has passed.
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
    private static final AgentDefinition OPERATOR = new AgentDefinition("operator", "Runs commands.", OPERATES,
            ModelSettings.NONE, ToolBinding.allOf("bash"), 5, Map.of());
    private static final AgentDefinition BOSS = new AgentDefinition("boss", "Delegates.", LEADS, ModelSettings.NONE,
            ToolBinding.allOf("bash", "pause"), 5, Map.of()).withSubAgents(List.of("operator"));
    private static final String REPORT_START = "[sub-agent session operator-1]";

    private final ScriptedGateway model = new ScriptedGateway();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final List<StreamEvent> heard = new CopyOnWriteArrayList<>();
    private final AtomicBoolean paused = new AtomicBoolean();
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
                into.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("test")));
                into.provide(ModelGateway.class, () -> model);
            }
        });
        registry.install(new JacksonPlugin());
        registry.install(new SessionPlugin());
        registry.install(new PebblePromptPlugin());
        registry.provide(TaskQueue.class, () -> queue);
        registry.install(new TaskQueuePlugin());
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(BOSS, OPERATOR)));
        registry.contribute(SessionToolResolver.class, SessionToolResolver.of(ToolResolver.of(List.of(bash(), pause()))));
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        registry.contribute(PermissionRuleSource.class, any -> List.of(new PermissionRule("bash", PermissionEffect.ASK)));
        registry.set(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit);
        registry.start();
        sessions = registry.get(SessionService.class);
        turns = registry.get(TurnService.class);
        lead = sessions.open(SessionSpec.of(UserId.of("ada"), BOSS));
        sessions.listen(lead.id(), SessionRecording.ofEvents(event -> heard.add(event.event())));
    }

    @AfterEach
    void stop() {
        queue.close();
        registry.close();
    }

    @Test
    void a_background_sub_agents_request_is_heard_on_the_lead_and_answered_with_its_ids() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        startBackgroundOperator();

        ApprovalRequested request = awaitRequest();
        Session child = registry.get(ChildSessionFactory.class).subAgentSession("operator-1", lead);
        assertThat(request.turnId()).isEqualTo(turns.unfinishedTurn(child.id()).orElseThrow().id());
        assertThat(request.originSessionId()).isEqualTo(child.id());
        assertThat(request.interruptionId()).isEqualTo("b1");
        assertThat(turns.openInterruptions(lead.id())).singleElement().satisfies(open -> {
            assertThat(open.turnId()).isEqualTo(request.turnId());
            assertThat(open.id()).isEqualTo("b1");
        });

        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        turns.resume(request.turnId(), List.of(InterruptionAnswer.approve(request.interruptionId())), TurnListener.NOBODY);

        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.APPROVED);
        assertThat(turns.openInterruptions(lead.id())).isEmpty();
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
        await(() -> turns.find(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);

        assertThat(turns.find(leadTurn).orElseThrow().interruptions()).hasSize(1);
        List<Interruption> open = turns.openInterruptions(lead.id());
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
        assertThat(turns.messages(background.sessionId(), background.id()))
                .filteredOn(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .singleElement().extracting(TurnMessage::text).asString()
                .contains("Nobody answered the approval request within 300 milliseconds");
        awaitReportAtLead("Ran it.");
        assertThat(turns.openInterruptions(lead.id())).isEmpty();

        // An answer that comes after the time limit finds the call answered: it is passed over.
        assertThatCode(() -> turns.resume(request.turnId(),
                List.of(InterruptionAnswer.approve(request.interruptionId())), TurnListener.NOBODY)).doesNotThrowAnyException();
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).hasSize(1);
    }

    @Test
    void a_time_limit_of_zero_rejects_at_once() throws InterruptedException {
        assemble(Duration.ZERO);
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Nobody let me."));

        Turn ended = awaitEnd(turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turns.messages(ended.sessionId(), ended.id()))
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
        await(() -> queue.get("approval-time-limit/" + leadTurn.value() + "/c1").isPresent());
        turns.resume(leadTurn, List.of(InterruptionAnswer.approve("c1")), TurnListener.NOBODY);
        awaitEnd(leadTurn);

        assertThat(queue.get("approval-time-limit/" + leadTurn.value() + "/c1")).get()
                .extracting(TaskRecord::status).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void a_turn_cancelled_while_it_asks_leaves_no_time_limit_waiting() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, call("c1", "bash", Map.of()));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        awaitRequest();
        await(() -> queue.get("approval-time-limit/" + leadTurn.value() + "/c1").isPresent());
        turns.cancel(leadTurn);
        awaitEnd(leadTurn);

        await(() -> queue.get("approval-time-limit/" + leadTurn.value() + "/c1").orElseThrow().status()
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
        await(() -> turns.find(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        Thread.sleep(200);

        assertThat(queue.get("approval-time-limit/" + leadTurn.value() + "/c1")).isEmpty();
        assertThat(turns.find(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        turns.resume(leadTurn, List.of(InterruptionAnswer.approve("c1")), TurnListener.NOBODY);
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Ran it.");
        assertThat(awaitResolved().resolution()).isEqualTo(ApprovalResolved.Resolution.APPROVED);
    }

    @Test
    void a_request_is_told_once_though_the_turn_parks_again_when_another_call_ends() throws InterruptedException {
        assemble(Duration.ofMinutes(10));
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "pause", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        ApprovalRequested request = awaitRequest();
        await(paused::get);
        // Woken by the pause's end, the turn parks again on the approval alone.
        await(() -> queue.children(leadTurn.value()).stream().allMatch(child -> child.status().terminal())
                && turns.find(leadTurn).orElseThrow().status() == TurnStatus.INTERRUPTED);
        Thread.sleep(200);
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);

        turns.resume(leadTurn, List.of(InterruptionAnswer.approve(request.interruptionId())), TurnListener.NOBODY);
        assertThat(awaitEnd(leadTurn).outcome().orElseThrow().text()).isEqualTo("Both done.");
    }

    // ── helpers ─────────────────────────────────────────────────────────────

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
        await(() -> turns.find(turnId).orElseThrow().status().isFinal());
        return turns.find(turnId).orElseThrow();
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

    private static Tool bash() {
        return tool("bash", () -> "ran bash");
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
