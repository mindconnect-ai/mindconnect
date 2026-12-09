package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptPlugin;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.ApprovalRequested;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.InputRequested;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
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
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskAdvisor;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * What a call asks somebody outside is a message of its session, and the answer is written onto
 * it: a question is open while it has none and its call still waits. The calls beside it go on
 * meanwhile, each writing its own result, and whoever answers reads the messages — the first
 * answer counts.
 */
class InterruptionMessageTest {

    /** Each agent answers from a script of its own and remembers what it was asked. */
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
    private static final AgentDefinition OPERATOR = AgentDefinition.builder()
            .name("operator")
            .description("Runs commands.")
            .instructions(OPERATES)
            .model("any")
            .toolBindings(ToolBinding.allOf("bash", "hold"))
            .maxRounds(5)
            .build();
    private static final AgentDefinition BOSS = AgentDefinition.builder()
            .name("boss")
            .description("Delegates.")
            .instructions(LEADS)
            .model("any")
            .toolBindings(ToolBinding.allOf("bash", "echo", "hold", "crash", "stubborn", "twice", "ask_user"))
            .maxRounds(8)
            .subAgents(List.of("operator"))
            .build();

    private final ScriptedGateway model = new ScriptedGateway();
    /** What outlives a runtime: the tasks, the sessions and their messages. */
    private final InMemoryTaskStore tasks = new InMemoryTaskStore();
    private final SessionRepository sessionRepository = new InMemorySessionRepository(ScopeSupplier.fixed(new Namespace("test")));
    private final SessionMessageRepository messageRepository = failingOnDispatch(
            new InMemorySessionMessageRepository(ScopeSupplier.fixed(new Namespace("test")), Clock.systemUTC()));
    private LocalTaskQueue queue = new LocalTaskQueue(tasks);
    private PluginRegistry registry = new DefaultPluginRegistry();
    private final List<StreamEvent> heard = new CopyOnWriteArrayList<>();
    private final AtomicInteger bashRuns = new AtomicInteger();
    private final AtomicInteger stubbornRuns = new AtomicInteger();
    private final AtomicInteger twiceRuns = new AtomicInteger();
    /** Keeps the {@code hold} tool running until a test lets it go. */
    private final CountDownLatch held = new CountDownLatch(1);
    /** While set, the store fails the next write of dispatch markers, as a store that is gone does. */
    private final AtomicBoolean storeFailsOnDispatch = new AtomicBoolean();
    /** While set, the next time limit that is started is lost, as with a process that died before starting it. */
    private final AtomicBoolean nextTimeLimitIsLost = new AtomicBoolean();
    private SessionService sessions;
    private TurnService turns;
    private Session lead;

    /** @param askFirst the tools a call of which asks for approval before it runs */
    private void assemble(Duration approvalTimeLimit, String... askFirst) {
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
        registry.provide(SessionRepository.class, () -> sessionRepository);
        registry.provide(SessionMessageRepository.class, () -> messageRepository);
        queue.addAdvisor(new TaskAdvisor() {
            @Override
            public TaskSubmission beforeSubmit(TaskSubmission submission) {
                return submission.type().equals("approval-time-limit") && nextTimeLimitIsLost.compareAndSet(true, false)
                        ? submission.withId("lost").after(Duration.ofDays(1)) : submission;
            }
        });
        registry.install(new SessionPlugin());
        registry.install(new PebblePromptPlugin());
        registry.provide(TaskQueue.class, () -> queue);
        registry.install(new TaskQueuePlugin());
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(BOSS, OPERATOR)));
        registry.contribute(SessionToolResolver.class, SessionToolResolver.of(ToolResolver.of(List.of(
                tool("bash", () -> "ran bash " + bashRuns.incrementAndGet()), tool("echo", () -> "echoed"), tool("crash", () -> "never"), stubborn(), hold(), twice()))));
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        // A call of "crash" takes its task down with it, as a worker that dies does.
        registry.around(SessionHook.TOOL_CALL, (invocation, next) -> {
            if (invocation.call().toolName().equals("crash")) {
                throw new IllegalStateException("the task is gone");
            }
            return next.apply(invocation);
        });
        registry.contribute(PermissionRuleSource.class, any -> List.of(askFirst).stream()
                .map(name -> new PermissionRule(name, PermissionEffect.ASK)).toList());
        registry.set(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit);
        registry.start();
        registry.startWork();
        sessions = registry.get(SessionService.class);
        turns = registry.get(TurnService.class);
        if (lead == null) {
            lead = sessions.open(SessionSpec.of(UserId.of("ada"), BOSS));
        }
        sessions.listen(lead.id(), SessionRecording.ofEvents(event -> heard.add(event.event())));
    }

    /** The runtime goes and another one starts on what it left: the same tasks, sessions and messages. */
    private void restart(Duration approvalTimeLimit, String... askFirst) {
        queue.close();
        registry.close();
        queue = new LocalTaskQueue(tasks);
        registry = new DefaultPluginRegistry();
        assemble(approvalTimeLimit, askFirst);
    }

    @AfterEach
    void stop() {
        held.countDown();
        queue.close();
        registry.close();
    }

    @Test
    void the_second_of_two_questions_stays_open_and_takes_its_answer_right_after_the_first_was_answered()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "bash", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1", "c2")));

        AnswerDelivery first = turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        List<String> openRightAfter = turns.getOpenInterruptions(lead.id()).stream().map(Interruption::id).toList();
        AnswerDelivery second = turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c2")));

        assertThat(first.notDelivered()).isEmpty();
        assertThat(openRightAfter).containsExactly("c2");
        assertThat(second.notDelivered()).isEmpty();
        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");
        assertThat(bashRuns).hasValue(2);
    }

    @Test
    void the_result_of_a_call_is_stored_and_told_while_the_call_beside_it_still_waits_for_its_answer()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "echo", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);

        await(() -> messages(turnId, TurnMessage.Type.TOOL_RESULT).size() == 1);

        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).singleElement().satisfies(result -> {
            assertThat(result.callId()).contains("c2");
            assertThat(result.text()).isEqualTo("echoed");
        });
        await(() -> heard.stream().anyMatch(event -> event instanceof TurnStreamEvent.ToolCallResult told
                && told.callId().equals("c2")));
        await(() -> openAt(turnId).equals(List.of("c1")));
        assertThat(turns.findTurn(turnId).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");
        // Each result is told once, by the call that wrote it: the turn that reads them afterwards tells none again.
        assertThat(heard).filteredOn(TurnStreamEvent.ToolCallResult.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.ToolCallResult) event).callId()).containsExactly("c2", "c1");
        assertThat(heard).filteredOn(event -> event instanceof TurnStreamEvent.MessageWritten written
                && written.message().type() == TurnMessage.Type.TOOL_RESULT).hasSize(2);
    }

    @Test
    void results_are_kept_in_the_order_the_calls_ended_and_the_model_reads_each_with_its_call() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "hold", Map.of()),
                ToolCall.of("c2", "echo", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> messages(turnId, TurnMessage.Type.TOOL_RESULT).size() == 1);

        held.countDown();
        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");

        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).extracting(result -> result.callId().orElseThrow())
                .containsExactly("c2", "c1");
        LlmPrompt second = model.requests.stream().filter(request -> request.instructions().startsWith(LEADS))
                .skip(1).findFirst().orElseThrow();
        assertThat(TurnHistory.asModelReadsIt(second.history()))
                .extracting(message -> message.type() + message.callId().map(callId -> " " + callId).orElse(""))
                .containsExactly("USER", "TOOL_CALL", "TOOL_RESULT c2", "TOOL_RESULT c1");
    }

    @Test
    void a_call_whose_task_is_run_again_after_its_result_runs_nothing_and_writes_no_second_result()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        awaitEnd(turnId);
        TaskRecord ran = queue.children(turnId.value()).getFirst();
        assertThat(ran.result()).isEqualTo("ok");

        String again = queue.submit(TaskSubmission.of(ran.type(), ran.payload()));
        await(() -> queue.get(again).orElseThrow().status().terminal());

        assertThat(queue.get(again).orElseThrow().result()).isEqualTo("ok");
        assertThat(bashRuns).hasValue(1);
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).singleElement()
                .extracting(TurnMessage::text).isEqualTo("ran bash 1");
    }

    @Test
    void a_call_woken_for_nothing_parks_again_and_asks_once() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        String callTask = queue.children(turnId.value()).getFirst().id();

        queue.notify(callTask, TaskNotification.from("somebody"));
        queue.notify(turnId.value(), TaskNotification.from("somebody"));
        await(() -> queue.get(callTask).orElseThrow().attempt() == 2
                && queue.get(callTask).orElseThrow().status() == TaskStatus.SUSPENDED
                && queue.get(turnId.value()).orElseThrow().status() == TaskStatus.SUSPENDED);

        assertThat(openAt(turnId)).containsExactly("c1");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).hasSize(1);
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);
        assertThat(bashRuns).hasValue(0);
        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        assertThat(awaitEnd(turnId).text()).isEqualTo("Done.");
    }

    @Test
    void a_call_whose_task_died_without_a_result_is_closed_by_the_turn_and_the_model_reads_why()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "crash", Map.of()),
                ToolCall.of("c2", "echo", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("One of them died."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);

        assertThat(awaitEnd(turnId).text()).isEqualTo("One of them died.");

        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).hasSize(2)
                .filteredOn(result -> result.callId().orElseThrow().equals("c1")).singleElement().satisfies(result -> {
                    assertThat(result.failed()).isTrue();
                    assertThat(result.text()).startsWith("Error: tool call was interrupted before completion")
                            .contains("the task is gone");
                });
        assertThat(heard).filteredOn(TurnStreamEvent.ToolCallFailed.class::isInstance).hasSize(1);
    }

    @Test
    void a_question_is_listed_while_a_sub_agent_beside_it_still_works() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "run_agent", Map.of("name", "operator", "message", "Hold on.")))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        model.add(OPERATES, call("h1", "hold", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Held."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it, and have it hold."), TurnListener.NOBODY);

        await(() -> openAt(turnId).equals(List.of("c1")));

        // It asks and works: the question is there to answer and shows in the status, but the turn does not stand still.
        assertThat(turns.findTurn(turnId).orElseThrow().standsStill()).isFalse();
        assertThat(turns.getOpenInterruptions(lead.id())).extracting(Interruption::id).containsExactly("c1");
        assertThat(turns.getSessionStatus(lead.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        await(() -> bashRuns.get() == 1);
        held.countDown();
        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");
    }

    @Test
    void a_question_and_its_answer_are_messages_of_the_asking_session_and_no_model_reads_them()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of("command", "ls")));
        model.add(LEADS, TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        Thread.sleep(300);

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approveForSession("c1")));
        awaitEnd(turnId);

        // The marker of a call is stored once the round that started it is over, which the call need not wait for.
        assertThat(turns.getMessages(lead.id(), turnId)).extracting(TurnMessage::type)
                .filteredOn(type -> type != TurnMessage.Type.TOOL_DISPATCHED).containsExactly(
                        TurnMessage.Type.USER, TurnMessage.Type.TOOL_CALL, TurnMessage.Type.INTERRUPTION,
                        TurnMessage.Type.TOOL_RESULT, TurnMessage.Type.ASSISTANT);
        // The call ran for as long as the tool took: the time the answer took is not in it.
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).singleElement()
                .satisfies(result -> assertThat(result.duration().orElseThrow()).isLessThan(Duration.ofMillis(300)));
        TurnMessage question = messages(turnId, TurnMessage.Type.INTERRUPTION).getFirst();
        assertThat(question.id()).isNotNull();
        assertThat(question.turnId()).isEqualTo(turnId);
        assertThat(question.content()).isEmpty();
        assertThat(question.metadata()).containsOnlyKeys("callId", "toolName", "kind", "details", "answer", "answerId", "answeredAt", "timedOut")
                .containsEntry("callId", "c1").containsEntry("toolName", "bash").containsEntry("kind", "tool_approval")
                .containsEntry("details", Map.of("tool", "bash", "arguments", Map.of("command", "ls"), "forSession", false))
                .containsEntry("answer", Map.of("approved", true, "remember", true)).containsEntry("timedOut", false);
        assertThat(question.interruptionAnsweredAt().orElseThrow()).isBeforeOrEqualTo(Instant.now());
        assertThat(question.interruptionAnswer()).contains(InterruptionAnswer.approveForSession("c1"));
        assertThat(model.requests).isNotEmpty().allSatisfy(request ->
                assertThat(request.history()).noneMatch(message -> message.type() == TurnMessage.Type.INTERRUPTION));
        // Told as it was written, when it was open, and again under the same id as it stands with its answer.
        assertThat(heard).filteredOn(TurnStreamEvent.MessageWritten.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.MessageWritten) event).message())
                .filteredOn(message -> message.type() == TurnMessage.Type.INTERRUPTION)
                .satisfiesExactly(told -> {
                    assertThat(told.id()).isEqualTo(question.id());
                    assertThat(told.interruptionAnswer()).isEmpty();
                }, told -> assertThat(told).isEqualTo(question));
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).hasSize(1);
    }

    @Test
    void the_first_answer_to_a_question_counts_and_a_second_is_not_delivered() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Then not."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        InterruptionAnswer approval = InterruptionAnswer.approve("c1");

        AnswerDelivery first = turns.submitResume(lead.id(), List.of(InterruptionAnswer.reject("c1", "no")));
        AnswerDelivery second = turns.submitResume(lead.id(), List.of(approval));

        assertThat(first.notDelivered()).isEmpty();
        assertThat(second.turns()).isEmpty();
        assertThat(second.notDelivered()).containsExactly(new NotDelivered(approval, Reason.NOT_WAITING));
        held.countDown();
        awaitEnd(turnId);
        assertThat(bashRuns).hasValue(0);
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement()
                .satisfies(question -> assertThat(question.interruptionAnswer()).contains(InterruptionAnswer.reject("c1", "no")));
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).singleElement()
                .extracting(event -> ((ApprovalResolved) event).resolution()).isEqualTo(ApprovalResolved.Resolution.REJECTED);
    }

    @Test
    void an_answer_that_comes_after_the_time_limit_is_not_delivered() throws InterruptedException {
        assemble(Duration.ofMillis(200), "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Nobody let me."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> messages(turnId, TurnMessage.Type.INTERRUPTION).stream().anyMatch(asked -> asked.interruptionAnswer().isPresent()));
        InterruptionAnswer late = InterruptionAnswer.approve("c1");

        AnswerDelivery delivery = turns.submitResume(lead.id(), List.of(late));

        assertThat(delivery.notDelivered()).containsExactly(new NotDelivered(late, Reason.NOT_WAITING));
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement().satisfies(question -> {
            assertThat(question.interruptionTimedOut()).isTrue();
            assertThat(question.interruptionAnswer().orElseThrow().approved()).isFalse();
        });
        held.countDown();
        awaitEnd(turnId);
        assertThat(bashRuns).hasValue(0);
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).singleElement()
                .extracting(event -> ((ApprovalResolved) event).resolution()).isEqualTo(ApprovalResolved.Resolution.TIMED_OUT);
    }

    @Test
    void a_time_limit_that_passes_after_the_answer_changes_nothing() throws InterruptedException {
        assemble(Duration.ofMillis(300), "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        await(() -> bashRuns.get() == 1);
        Thread.sleep(500);

        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement().satisfies(question -> {
            assertThat(question.interruptionTimedOut()).isFalse();
            assertThat(question.interruptionAnswer().orElseThrow().approved()).isTrue();
        });
        assertThat(heard).filteredOn(ApprovalResolved.class::isInstance).hasSize(1);
        held.countDown();
        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");
    }

    @Test
    void a_call_that_needs_approval_to_ask_the_user_asks_twice_and_the_users_reply_is_its_result()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "ask_user");
        model.add(LEADS, call("c1", "ask_user", Map.of("question", "Which city?")));
        model.add(LEADS, TurnMessage.assistant("Berlin it is."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Weather?"), TurnListener.NOBODY);
        await(() -> openKinds(turnId).equals(List.of(Interruption.TOOL_APPROVAL)));

        AnswerDelivery approved = turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        await(() -> openKinds(turnId).equals(List.of(Interruption.USER_INPUT)));
        assertThat(turns.findTurn(turnId).orElseThrow().interruptions()).singleElement()
                .satisfies(open -> assertThat(open.question()).contains("Which city?"));
        AnswerDelivery replied = turns.submitResume(lead.id(), List.of(InterruptionAnswer.text("c1", "Berlin")));

        assertThat(approved.notDelivered()).isEmpty();
        assertThat(replied.notDelivered()).isEmpty();
        assertThat(awaitEnd(turnId).text()).isEqualTo("Berlin it is.");
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).singleElement()
                .extracting(TurnMessage::text).isEqualTo("Berlin");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).extracting(message -> message.interruptionKind().orElseThrow())
                .containsExactly(Interruption.TOOL_APPROVAL, Interruption.USER_INPUT);
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).extracting(TurnMessage::interruptionAnswer)
                .containsExactly(Optional.of(InterruptionAnswer.approve("c1")), Optional.of(InterruptionAnswer.text("c1", "Berlin")));
        // An answer in words has no event of its own: the question told again says it.
        assertThat(heard).filteredOn(TurnStreamEvent.MessageWritten.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.MessageWritten) event).message())
                .filteredOn(message -> message.interruptionKind().filter(Interruption.USER_INPUT::equals).isPresent())
                .extracting(TurnMessage::interruptionAnswer)
                .containsExactly(Optional.empty(), Optional.of(InterruptionAnswer.text("c1", "Berlin")));
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);
        assertThat(heard).filteredOn(InputRequested.class::isInstance).hasSize(1);
    }

    @Test
    void an_answer_of_another_shape_than_the_question_is_not_delivered() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "ask_user", Map.of("question", "Which city?")))));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it and ask."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1", "c2")));
        List<InterruptionAnswer> crossed = List.of(InterruptionAnswer.text("c1", "Berlin"), InterruptionAnswer.approve("c2"));

        AnswerDelivery delivery = turns.submitResume(lead.id(), crossed);

        assertThat(delivery.notDelivered()).extracting(NotDelivered::reason)
                .containsExactly(Reason.WRONG_KIND, Reason.WRONG_KIND);
        assertThat(delivery.notDelivered()).extracting(NotDelivered::answer).isEqualTo(crossed);
        assertThat(delivery.turns()).isEmpty();
        assertThat(openAt(turnId)).containsExactly("c1", "c2");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).hasSize(2)
                .allSatisfy(question -> assertThat(question.interruptionAnswer()).isEmpty());

        // Still open, it takes the answer of its kind; a second one finds nothing waiting.
        assertThat(turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1"))).notDelivered()).isEmpty();
        assertThat(turns.submitResume(lead.id(), List.of(InterruptionAnswer.reject("c1", "twice"))).notDelivered())
                .containsExactly(new NotDelivered(InterruptionAnswer.reject("c1", "twice"), Reason.NOT_WAITING));
        turns.cancel(turnId);
    }

    @Test
    void a_call_refused_before_in_its_turn_is_refused_again_without_a_second_question() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of("command", "rm -rf build")));
        model.add(LEADS, call("c2", "bash", Map.of("command", "rm -rf build")));
        model.add(LEADS, TurnMessage.assistant("Then not."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Clean up."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.reject("c1", "too risky")));

        assertThat(awaitEnd(turnId).text()).isEqualTo("Then not.");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).hasSize(1);
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).hasSize(2).allSatisfy(result -> {
            assertThat(result.failed()).isTrue();
            assertThat(result.text()).contains("The user did not approve this call: too risky");
        });
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(1);
        assertThat(bashRuns).hasValue(0);
    }

    @Test
    void an_approval_for_the_session_that_an_earlier_answer_beat_approves_nothing_beside_it() throws InterruptedException {
        registry.set(PermissionPlugin.PERMISSION_MODE, PermissionMode.ASK);
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of("command", "ls")),
                ToolCall.of("c2", "bash", Map.of("command", "rm -rf build")))));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1", "c2")));
        InterruptionAnswer late = InterruptionAnswer.approveForSession("c1");

        AnswerDelivery delivery = turns.submitResume(turnId, List.of(InterruptionAnswer.reject("c1", "no"), late));

        assertThat(delivery.notDelivered()).containsExactly(new NotDelivered(late, Reason.NOT_WAITING));
        assertThat(openAt(turnId)).containsExactly("c2");
        assertThat(bashRuns).hasValue(0);
        turns.cancel(turnId);
    }

    @Test
    void a_rejected_call_never_runs_though_its_tool_was_approved_for_the_session_beside_it() throws InterruptedException {
        registry.set(PermissionPlugin.PERMISSION_MODE, PermissionMode.ASK);
        // Should the rejected call reach the hooks, it is held until the approval beside it is remembered.
        registry.before(SessionHook.TOOL_CALL, invocation -> {
            while (invocation.call().callId().equals("c2") && invocation.answer().isPresent() && bashRuns.get() == 0) {
                Thread.onSpinWait();
            }
            return BeforeOutcome.proceed(invocation);
        });
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of("command", "ls")),
                ToolCall.of("c2", "bash", Map.of("command", "rm -rf build")))));
        model.add(LEADS, TurnMessage.assistant("One done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1", "c2")));
        InterruptionAnswer rejection = InterruptionAnswer.reject("c2", "too risky");

        turns.submitResume(turnId, List.of(InterruptionAnswer.approveForSession("c1"), rejection));

        assertThat(awaitEnd(turnId).text()).isEqualTo("One done.");
        assertThat(TurnHistory.resultOf(turns.getMessages(lead.id(), turnId), "c2")).hasValueSatisfying(result -> {
            assertThat(result.text()).isEqualTo(rejection.refusal());
            assertThat(result.failed()).isTrue();
            assertThat(result.duration()).isEmpty();
        });
        assertThat(bashRuns).hasValue(1);
    }

    @Test
    void an_answer_to_a_question_of_a_stopped_turn_is_not_delivered_and_nothing_stays_open() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of()));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        InterruptionAnswer late = InterruptionAnswer.approve("c1");

        turns.cancel(turnId);
        assertThat(awaitEnd(turnId).status()).isEqualTo(TurnStatus.CANCELLED);
        AnswerDelivery delivery = turns.submitResume(lead.id(), List.of(late));

        assertThat(delivery.notDelivered()).containsExactly(new NotDelivered(late, Reason.NOT_WAITING));
        assertThat(turns.getOpenInterruptions(lead.id())).isEmpty();
        assertThat(turns.findTurn(turnId).orElseThrow().interruptions()).isEmpty();
        await(() -> turns.getSessionStatus(lead.id()) == SessionStatus.IDLE);
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement()
                .satisfies(question -> assertThat(question.interruptionAnswer()).isEmpty());
        assertThat(bashRuns).hasValue(0);
    }

    @Test
    void a_turn_resumed_with_an_answer_stands_still_at_the_next_question_and_not_at_the_one_answered()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "bash", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1", "c2")));

        // The turn waits for nothing but answers: it stands still, though its task is parked on its calls.
        Turn asking = turns.awaitStandstill(turnId, Duration.ofSeconds(2));
        assertThat(asking.status()).isEqualTo(TurnStatus.INTERRUPTED);
        TaskRecord turnTask = queue.get(turnId.value()).orElseThrow();
        assertThat(turnTask.status()).isEqualTo(TaskStatus.SUSPENDED);
        assertThat(turnTask.waitingFor()).hasSize(2);

        turns.submitResume(turnId, List.of(InterruptionAnswer.approve("c1")));
        Turn stood = turns.awaitStandstill(turnId, Duration.ofSeconds(2));

        assertThat(stood.interruptions()).extracting(Interruption::id).containsExactly("c2");
        assertThat(stood.status()).isEqualTo(TurnStatus.INTERRUPTED);
        turns.submitResume(turnId, List.of(InterruptionAnswer.approve("c2")));
        assertThat(turns.awaitStandstill(turnId, Duration.ofSeconds(5)).text()).isEqualTo("Both done.");
    }

    @Test
    void a_sub_agents_question_is_listed_and_answered_at_the_lead_and_kept_in_the_sub_agents_session()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.")));
        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("b1")));
        Interruption asked = turns.getOpenInterruptions(lead.id()).getFirst();
        Session child = registry.get(ChildSessionFactory.class).subAgentSession("operator-1", lead);

        assertThat(asked.sessionId()).isEqualTo(child.id());
        assertThat(turns.findTurn(turnId).orElseThrow().status()).isEqualTo(TurnStatus.INTERRUPTED);
        AnswerDelivery delivery = turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("b1")));

        assertThat(delivery.notDelivered()).isEmpty();
        assertThat(delivery.turns()).containsExactly(turnId);
        assertThat(awaitEnd(turnId).text()).isEqualTo("The operator ran it.");
        assertThat(turns.getMessages(child.id(), asked.turnId())).extracting(TurnMessage::type)
                .containsSubsequence(TurnMessage.Type.INTERRUPTION, TurnMessage.Type.TOOL_RESULT);
        assertThat(turns.getMessages(child.id(), asked.turnId()))
                .filteredOn(message -> message.type() == TurnMessage.Type.INTERRUPTION).singleElement()
                .satisfies(question -> assertThat(question.interruptionAnswer()).contains(InterruptionAnswer.approve("b1")));
        assertThat(turns.getMessages(lead.id(), turnId)).noneMatch(message -> message.type() == TurnMessage.Type.INTERRUPTION);
    }

    @Test
    void an_answer_to_a_background_sub_agents_question_names_that_sub_agents_turn() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);
        awaitEnd(leadTurn);
        await(() -> turns.getOpenInterruptions(lead.id()).size() == 1);
        Interruption asked = turns.getOpenInterruptions(lead.id()).getFirst();

        AnswerDelivery delivery = turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("b1")));

        assertThat(asked.turnId()).isNotEqualTo(leadTurn);
        assertThat(delivery.turns()).containsExactly(asked.turnId());
        assertThat(delivery.notDelivered()).isEmpty();
        await(() -> bashRuns.get() == 1);
    }

    @Test
    void a_call_left_parked_on_an_answered_question_goes_on_when_a_runtime_starts() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        String callTask = queue.children(turnId.value()).getFirst().id();
        await(() -> queue.get(callTask).orElseThrow().status() == TaskStatus.SUSPENDED);
        // As a process leaves it that died between keeping the answer and waking the call.
        TurnMessage question = messages(turnId, TurnMessage.Type.INTERRUPTION).getFirst();
        registry.get(SessionStore.class).updateMessageMetadata(lead.id(), question.id(), metadata -> question
                .withMetadata(metadata).withInterruptionAnswer("a1", InterruptionAnswer.approve("c1"), Instant.now(), false)
                .metadata());
        Thread.sleep(100);
        assertThat(queue.get(callTask).orElseThrow().status()).isEqualTo(TaskStatus.SUSPENDED);

        assertThat(turns.getOpenInterruptions(lead.id())).as("there is no card to answer on a second time").isEmpty();

        restart(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");

        await(() -> queue.get(turnId.value()).orElseThrow().status().terminal());
        assertThat(turns.findTurn(turnId).orElseThrow().text()).isEqualTo("Done.");
        assertThat(bashRuns).hasValue(1);
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).hasSize(1);
    }

    @Test
    void a_turn_that_fails_stops_its_calls_and_closes_them_before_the_sessions_next_turn() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, call("c1", "hold", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Fine."));
        storeFailsOnDispatch.set(true);

        TurnId failed = turns.submit(TurnRequest.text(lead.id(), "Hold on."), TurnListener.NOBODY);
        assertThat(awaitEnd(failed).status()).isEqualTo(TurnStatus.FAILED);
        TurnId next = turns.submit(TurnRequest.text(lead.id(), "Again."), TurnListener.NOBODY);

        assertThat(awaitEnd(next).text()).isEqualTo("Fine.");
        // The call was told to stop with its turn, and has the result that says why — before the next turn wrote anything.
        assertThat(queue.children(failed.value())).allSatisfy(call -> assertThat(call.status().terminal()).isTrue());
        assertThat(messages(failed, TurnMessage.Type.TOOL_RESULT)).singleElement().satisfies(closing -> {
            assertThat(closing.failed()).isTrue();
            assertThat(closing.text()).isEqualTo("The turn failed before the tool finished: the store is gone");
        });
        List<TurnMessage> said = registry.get(SessionStore.class).messages(lead.id());
        assertThat(said.indexOf(messages(failed, TurnMessage.Type.TOOL_RESULT).getFirst()))
                .isLessThan(said.indexOf(messages(next, TurnMessage.Type.USER).getFirst()));
        // Told as a call's own result is: its event first, then the message.
        assertThat(heard).filteredOn(TurnStreamEvent.ToolCallFailed.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.ToolCallFailed) event).callId()).containsExactly("c1");
        awaitToldAsStored(failed);
    }

    @Test
    void a_call_that_asks_for_approval_a_second_time_has_a_time_limit_for_that_question_too() throws InterruptedException {
        assemble(Duration.ofMillis(400), "twice");
        model.add(LEADS, call("c1", "twice", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Nobody let me."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));

        // Nobody answers what the call asks next: its own time limit does.
        assertThat(awaitEnd(turnId).text()).isEqualTo("Nobody let me.");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).extracting(TurnMessage::interruptionTimedOut)
                .containsExactly(false, true);
        assertThat(twiceRuns).hasValue(1);
    }

    @Test
    void a_question_whose_time_limit_was_never_started_gets_it_when_its_call_is_woken() throws InterruptedException {
        assemble(Duration.ofMillis(300), "bash");
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Nobody let me."));
        nextTimeLimitIsLost.set(true);
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        String callTask = queue.children(turnId.value()).getFirst().id();
        await(() -> queue.get(callTask).orElseThrow().status() == TaskStatus.SUSPENDED);
        Thread.sleep(500);
        assertThat(openAt(turnId)).containsExactly("c1");

        // As the queue runs a call again whose worker died after it asked: it finds its question open.
        queue.notify(callTask, TaskNotification.from("test"));

        assertThat(awaitEnd(turnId).text()).isEqualTo("Nobody let me.");
        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement()
                .satisfies(asked -> assertThat(asked.interruptionTimedOut()).isTrue());
        assertThat(bashRuns).hasValue(0);
    }

    @Test
    void a_call_the_time_limit_rejected_is_asked_about_again_when_the_model_makes_it_again() throws InterruptedException {
        assemble(Duration.ofMillis(200), "bash");
        model.add(LEADS, call("c1", "bash", Map.of("command", "ls")));
        model.add(LEADS, call("c2", "bash", Map.of("command", "ls")));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);

        // Nobody decided anything about the first call: the same call asks again.
        await(() -> openAt(turnId).equals(List.of("c2")));

        assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).extracting(asked -> asked.callId().orElseThrow())
                .containsExactly("c1", "c2");
        assertThat(heard).filteredOn(ApprovalRequested.class::isInstance).hasSize(2);
        turns.cancel(turnId);
    }

    @Test
    void a_listener_put_on_a_waiting_turn_before_its_answer_misses_nothing_of_how_it_goes_on() throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> openAt(turnId).equals(List.of("c1")));
        List<String> told = new CopyOnWriteArrayList<>();
        List<Turn> ends = new CopyOnWriteArrayList<>();

        Subscription following = turns.listen(turnId, new TurnListener() {
            @Override
            public void listening(TurnId listened, Subscription place) {
                told.add("listening " + listened.equals(turnId));
            }

            @Override
            public void event(TurnEvent event) {
                told.add(event.kind());
            }

            @Override
            public void ended(Turn turn) {
                ends.add(turn);
            }
        });
        // A reply in words is no answer to an approval: nothing goes on because of it, and nothing is heard.
        AnswerDelivery passedOver = turns.submitResume(turnId, List.of(InterruptionAnswer.text("c1", "go ahead")));
        assertThat(passedOver.turns()).isEmpty();
        assertThat(told).as("in place, and told so first, before anything is said").containsExactly("listening true");

        AnswerDelivery delivered = turns.submitResume(turnId, List.of(InterruptionAnswer.approve("c1")));

        assertThat(delivered.turns()).containsExactly(turnId);
        await(() -> !ends.isEmpty());
        assertThat(told).as("from the answered question on, to the turn's end")
                .containsSubsequence("listening true", "message", "approval_resolved", "resumed", "tool_call_result",
                        "asking_llm", "done");
        assertThat(ends).singleElement().satisfies(ended -> assertThat(ended.text()).isEqualTo("Done."));
        following.close();
        assertThatThrownBy(() -> turns.listen(TurnId.of("no-such-turn"), TurnListener.NOBODY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void whoever_hears_of_a_question_finds_the_tree_asking_and_may_answer_at_once() throws InterruptedException {
        List<SessionStatus> statusWhenAsked = new CopyOnWriteArrayList<>();
        List<AnswerDelivery> deliveries = new CopyOnWriteArrayList<>();
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        sessions.listen(lead.id(), SessionRecording.ofEvents(event -> {
            if (event.event() instanceof ApprovalRequested requested) {
                statusWhenAsked.add(turns.getSessionStatus(lead.id()));
                deliveries.add(turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve(requested.interruptionId()))));
            }
        }));
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Done."));

        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);

        assertThat(awaitEnd(turnId).text()).isEqualTo("Done.");
        assertThat(statusWhenAsked).containsExactly(SessionStatus.NEEDS_APPROVAL);
        assertThat(deliveries).singleElement().satisfies(delivery -> assertThat(delivery.notDelivered()).isEmpty());
        assertThat(bashRuns).hasValue(1);
    }

    @Test
    void of_two_answers_given_at_once_one_is_kept_one_delivered_and_one_told() throws Exception {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        for (int round = 0; round < 25; round++) {
            String callId = "c" + round;
            model.add(LEADS, call(callId, "bash", Map.of("round", round)));
            model.add(LEADS, TurnMessage.assistant("Done " + round + "."));
            TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
            await(() -> openAt(turnId).equals(List.of(callId)));
            int resolvedBefore = (int) heard.stream().filter(ApprovalResolved.class::isInstance).count();
            CountDownLatch together = new CountDownLatch(1);
            List<AnswerDelivery> deliveries = new CopyOnWriteArrayList<>();
            List<Thread> answering = List.of(InterruptionAnswer.approve(callId), InterruptionAnswer.reject(callId, "no")).stream()
                    .map(answer -> Thread.ofPlatform().start(() -> {
                        try {
                            together.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        deliveries.add(turns.submitResume(lead.id(), List.of(answer)));
                    })).toList();

            together.countDown();
            for (Thread thread : answering) {
                thread.join();
            }

            assertThat(awaitEnd(turnId).text()).isEqualTo("Done " + round + ".");
            assertThat(deliveries).as("round %d", round).filteredOn(delivery -> delivery.notDelivered().isEmpty()).hasSize(1);
            assertThat(heard.stream().filter(ApprovalResolved.class::isInstance).count()).isEqualTo(resolvedBefore + 1);
            assertThat(messages(turnId, TurnMessage.Type.INTERRUPTION)).singleElement()
                    .satisfies(question -> assertThat(question.interruptionAnswer()).isPresent());
            assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).hasSize(1);
        }
    }

    @Test
    void a_call_that_ends_after_its_turn_was_stopped_writes_nothing_and_is_closed_once_before_the_next_turn()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, call("c1", "stubborn", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Next."));
        TurnId stopped = turns.submit(TurnRequest.text(lead.id(), "Run it."), TurnListener.NOBODY);
        await(() -> stubbornRuns.get() == 1);

        turns.cancel(stopped);
        TurnId next = turns.submit(TurnRequest.text(lead.id(), "Go on."), TurnListener.NOBODY);

        assertThat(awaitEnd(next).text()).isEqualTo("Next.");
        Thread.sleep(300);
        assertThat(messages(stopped, TurnMessage.Type.TOOL_RESULT)).singleElement().satisfies(closing -> {
            assertThat(closing.failed()).isTrue();
            assertThat(closing.text()).contains("Cancelled by user");
        });
        List<TurnMessage> session = registry.get(SessionStore.class).messages(lead.id());
        int nextBegins = session.indexOf(turns.getMessages(lead.id(), next).getFirst());
        assertThat(session.subList(nextBegins, session.size())).allSatisfy(message ->
                assertThat(message.turnId()).isEqualTo(next));
    }

    @Test
    void a_call_that_ended_without_a_result_among_the_messages_is_closed_by_the_turn_which_does_not_spin()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "echo", Map.of()),
                ToolCall.of("c2", "hold", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Both done."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run both."), TurnListener.NOBODY);
        await(() -> messages(turnId, TurnMessage.Type.TOOL_RESULT).size() == 1);
        SessionStore store = registry.get(SessionStore.class);
        long place = store.history(lead.id()).stream()
                .filter(stored -> stored.message().type() == TurnMessage.Type.TOOL_RESULT).findFirst().orElseThrow().sequence();
        store.deleteRange(lead.id(), place, place);

        held.countDown();

        assertThat(awaitEnd(turnId).text()).isEqualTo("Both done.");
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).hasSize(2)
                .filteredOn(result -> result.callId().orElseThrow().equals("c1")).singleElement()
                .satisfies(result -> assertThat(result.text()).contains("interrupted before completion",
                        "its task ended without a result"));
        assertThat(queue.get(turnId.value()).orElseThrow().attempt()).isLessThan(10);
    }

    @Test
    void three_calls_side_by_side_are_told_as_they_are_stored_and_the_model_reads_one_result_for_each()
            throws InterruptedException {
        assemble(PermissionPlugin.NO_APPROVAL_TIME_LIMIT, "bash");
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "echo", Map.of()),
                ToolCall.of("c3", "run_agent", Map.of("name", "operator", "message", "Hold on.")))));
        model.add(LEADS, TurnMessage.assistant("All done."));
        model.add(OPERATES, call("h1", "hold", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Held."));
        TurnId turnId = turns.submit(TurnRequest.text(lead.id(), "Run all three."), TurnListener.NOBODY);

        // The fast call's result is there while the one beside it asks and the sub-agent still works.
        await(() -> messages(turnId, TurnMessage.Type.TOOL_RESULT).size() == 1 && openAt(turnId).equals(List.of("c1")));
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).extracting(result -> result.callId().orElseThrow())
                .containsExactly("c2");
        awaitToldAsStored(turnId);

        turns.submitResume(lead.id(), List.of(InterruptionAnswer.approve("c1")));
        await(() -> messages(turnId, TurnMessage.Type.TOOL_RESULT).size() == 2);
        awaitToldAsStored(turnId);

        held.countDown();
        assertThat(awaitEnd(turnId).text()).isEqualTo("All done.");
        awaitToldAsStored(turnId);
        assertThat(messages(turnId, TurnMessage.Type.TOOL_RESULT)).extracting(result -> result.callId().orElseThrow())
                .containsExactly("c2", "c1", "c3");
        assertThat(heard).filteredOn(TurnStreamEvent.ToolCallResult.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.ToolCallResult) event).callId()).contains("c2", "c1", "c3")
                .doesNotHaveDuplicates();
        LlmPrompt last = model.requests.stream().filter(request -> request.instructions().startsWith(LEADS))
                .reduce((earlier, later) -> later).orElseThrow();
        assertThat(TurnHistory.asModelReadsIt(last.history()))
                .extracting(message -> message.type() + message.callId().map(callId -> " " + callId).orElse(""))
                .containsExactly("USER", "TOOL_CALL", "TOOL_RESULT c2", "TOOL_RESULT c1", "TOOL_RESULT c3");
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /**
     * Every message of the turn that is stored is told and nothing else, a question once more when
     * it is answered: a message is told a moment after it is stored, and two calls that write at
     * once are told in either order.
     */
    private void awaitToldAsStored(TurnId turnId) throws InterruptedException {
        await(() -> toldOf(turnId).containsAll(storedOf(turnId)));
        List<String> answered = messages(turnId, TurnMessage.Type.INTERRUPTION).stream()
                .filter(question -> question.interruptionAnswer().isPresent()).map(TurnMessage::id).toList();
        await(() -> toldOf(turnId).size() == storedOf(turnId).size() + answered.size());
        assertThat(toldOf(turnId)).containsExactlyInAnyOrderElementsOf(
                Stream.concat(storedOf(turnId).stream(), answered.stream()).toList());
    }

    /** The ids of the turn's messages as the store has them, in their order. */
    private List<String> storedOf(TurnId turnId) {
        return turns.getMessages(lead.id(), turnId).stream().map(TurnMessage::id).toList();
    }

    /** The ids of the turn's messages as they were told on the session's stream, in the order told. */
    private List<String> toldOf(TurnId turnId) {
        return heard.stream().filter(TurnStreamEvent.MessageWritten.class::isInstance)
                .map(event -> ((TurnStreamEvent.MessageWritten) event).message())
                .filter(message -> turnId.equals(message.turnId())).map(TurnMessage::id).toList();
    }

    private List<String> openAt(TurnId turnId) {
        return turns.findTurn(turnId).orElseThrow().interruptions().stream().map(Interruption::id).toList();
    }

    private List<String> openKinds(TurnId turnId) {
        return turns.findTurn(turnId).orElseThrow().interruptions().stream().map(Interruption::kind).toList();
    }

    private List<TurnMessage> messages(TurnId turnId, TurnMessage.Type type) {
        return turns.getMessages(lead.id(), turnId).stream().filter(message -> message.type() == type).toList();
    }

    private Turn awaitEnd(TurnId turnId) throws InterruptedException {
        await(() -> turns.findTurn(turnId).orElseThrow().status().isFinal());
        return turns.findTurn(turnId).orElseThrow();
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

    /** Takes no notice of being told to stop: it comes back a while after its first interrupt. */
    private Tool stubborn() {
        return tool("stubborn", () -> {
            stubbornRuns.incrementAndGet();
            long until = Long.MAX_VALUE;
            while (System.currentTimeMillis() < until) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    until = Math.min(until, System.currentTimeMillis() + 200);
                }
            }
            return "came back late";
        });
    }

    /** Asks for an approval itself the first time it runs, and answers the second time. */
    private Tool twice() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("twice", "A tool.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return twiceRuns.incrementAndGet() == 1
                        ? ToolOutput.interrupt(Interruption.TOOL_APPROVAL, Map.of("tool", "twice")) : ToolOutput.ok("ran twice");
            }
        };
    }

    private SessionMessageRepository failingOnDispatch(SessionMessageRepository kept) {
        return new SessionMessageRepository() {
            @Override
            public List<StoredMessage> findBySession(SessionId session) {
                return kept.findBySession(session);
            }

            @Override
            public List<StoredMessage> findByTurn(SessionId session, TurnId turn) {
                return kept.findByTurn(session, turn);
            }

            @Override
            public List<StoredMessage> append(SessionId session, List<TurnMessage> messages) {
                if (messages.stream().anyMatch(message -> message.type() == TurnMessage.Type.TOOL_DISPATCHED)
                        && storeFailsOnDispatch.compareAndSet(true, false)) {
                    throw new IllegalStateException("the store is gone");
                }
                return kept.append(session, messages);
            }

            @Override
            public void restore(SessionId session, List<StoredMessage> messages) {
                kept.restore(session, messages);
            }

            @Override
            public Optional<StoredMessage> update(SessionId session, String messageId, UnaryOperator<TurnMessage> change) {
                return kept.update(session, messageId, change);
            }

            @Override
            public int deleteRange(SessionId session, long from, long to) {
                return kept.deleteRange(session, from, to);
            }
        };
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

    private static Tool tool(String name, Supplier<String> result) {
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
