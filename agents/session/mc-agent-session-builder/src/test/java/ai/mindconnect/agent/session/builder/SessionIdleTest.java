package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Waiting for work to end, on the real task-queue runtime — in memory and on files: a turn is
 * waited for until it stands still, a session tree until nothing in it works any more, a sub-agent
 * in the background included, or until something in it asks; one that waits for an answer says
 * which kind, and the answer is given to the session, which finds the turn that waits.
 */
@Timeout(60)
class SessionIdleTest {

    /** Each agent answers from a script of its own; an agent's calls may be held until the test lets them go. */
    private static final class ScriptedGateway implements ModelGateway {
        private final Map<String, Deque<TurnMessage>> scripts = new ConcurrentHashMap<>();
        private final Map<String, CompletableFuture<Void>> holds = new ConcurrentHashMap<>();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        void add(String instructions, TurnMessage answer) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).add(answer);
        }

        CompletableFuture<Void> hold(String instructions) {
            return holds.computeIfAbsent(instructions, key -> new CompletableFuture<>());
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            prompts.add(request);
            String agent = scripts.keySet().stream().filter(request.instructions()::startsWith).findFirst().orElse("");
            holds.getOrDefault(agent, CompletableFuture.completedFuture(null)).join();
            TurnMessage answer;
            synchronized (this) {
                Deque<TurnMessage> script = scripts.getOrDefault(agent, new ArrayDeque<>());
                answer = script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop();
            }
            return LlmAnswer.of(List.of(answer), Usage.of(10, 1));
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
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();
    private static final AgentDefinition LEAD = AgentDefinition.builder()
            .name("lead")
            .description("Delegates.")
            .instructions(LEADS)
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .subAgents(List.of("operator"))
            .build();
    private static final String REPORT_START = "[sub-agent session operator-1]";
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(10);

    @TempDir
    Path directory;

    private final ScriptedGateway model = new ScriptedGateway();
    private SessionRuntime runtime;
    private TurnService turnService;

    static Stream<Arguments> queues() {
        return Stream.of(
                Arguments.of("in memory", (Function<Path, List<Plugin>>) any -> List.of()),
                Arguments.of("on files", (Function<Path, List<Plugin>>) any ->
                        List.of(new FileSessionRepositoryPlugin(), new FileTaskQueuePlugin())));
    }

    private Session open(Function<Path, List<Plugin>> stores) {
        PluginRegistry registry = new DefaultPluginRegistry();
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class);
        stores.apply(directory).forEach(builder::plugin);
        runtime = builder.build();
        turnService = registry.get(TurnService.class);
        return runtime.sessionService().open(SessionSpec.of(LEAD));
    }

    @AfterEach
    void close() {
        model.holds.values().forEach(hold -> hold.complete(null));
        if (runtime != null) {
            runtime.close();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void a_plain_turn_is_waited_for_until_it_has_ended(String queue,
                                                        Function<Path, List<Plugin>> stores)
            throws Exception {
        Session session = open(stores);
        model.add(LEADS, TurnMessage.assistant("Hello."));

        TurnId turnId = turns().submit(TurnRequest.text(session.id(), "Hi."), TurnListener.NOBODY);

        assertThat(stopped(turnId).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(turns().getSessionStatus(session.id())).isEqualTo(SessionStatus.IDLE);
        // A turn that has ended already is returned at once.
        assertThat(turnService.awaitStandstill(turnId, Duration.ZERO).status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void a_session_is_busy_until_its_background_sub_agent_has_reported_after_the_leads_turn(
            String queue, Function<Path, List<Plugin>> stores) throws Exception {
        Session session = open(stores);
        CompletableFuture<Void> operatorMayAnswer = model.hold(OPERATES);
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        model.add(LEADS, TurnMessage.assistant("The operator ran it."));

        TurnId leadTurn = turns().submit(TurnRequest.text(session.id(), "Have it run."), TurnListener.NOBODY);
        Turn ended = stopped(leadTurn);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turns().findUnfinishedTurn(session.id())).isEmpty();
        // The lead's turn has ended, its sub-agent works on: not idle, and a short wait times out.
        assertThat(turns().getSessionStatus(session.id())).isEqualTo(SessionStatus.BUSY);
        assertThat(turnService.awaitIdle(session.id(), Duration.ofMillis(300))).isEqualTo(SessionStatus.BUSY);

        operatorMayAnswer.complete(null);

        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(model.prompts).anyMatch(prompt -> prompt.instructions().startsWith(LEADS)
                && prompt.history().getLast().text().equals(REPORT_START + "\n\nRan it."));
        assertThat(runtime.sessionService().getMessages(session.id())).last().extracting(TurnMessage::text).isEqualTo("The operator ran it.");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void a_session_that_waits_for_an_approval_needs_an_answer_and_goes_on_once_the_session_is_answered(
            String queue, Function<Path, List<Plugin>> stores) throws Exception {
        Session session = open(stores);
        model.add(LEADS, call("c1", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Ran it."));

        TurnId turnId = turns().submit(TurnRequest.text(session.id(), "Run it."), TurnListener.NOBODY);

        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        Turn waiting = stopped(turnId);
        assertThat(waiting.waitsForAnswer()).isTrue();
        Interruption open = turns().getOpenInterruptions(session.id()).getFirst();
        assertThat(open.toolApproval()).hasValueSatisfying(asked -> assertThat(asked.toolName()).isEqualTo("bash"));

        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve(open.id()))).turns().stream().findFirst()).contains(turnId);

        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(turns().findTurn(turnId).orElseThrow().outcome().orElseThrow().text()).isEqualTo("Ran it.");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void an_answer_to_the_session_reaches_a_background_sub_agent_and_an_unknown_id_delivers_nothing(
            String queue, Function<Path, List<Plugin>> stores) throws Exception {
        Session session = open(stores);
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        TurnId leadTurn = turns().submit(TurnRequest.text(session.id(), "Have it run."), TurnListener.NOBODY);

        // A question outweighs work: the wait is over as soon as the sub-agent asks, whether or not the
        // lead's turn has ended by then, so the lead's turn is waited for by itself.
        assertThat(stopped(leadTurn).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        Interruption open = turns().getOpenInterruptions(session.id()).getFirst();
        assertThat(open.id()).isEqualTo("b1");
        assertThat(open.sessionId()).isNotEqualTo(session.id().value());

        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("nothing-waits-under-this-id"))).turns().stream().findFirst()).isEmpty();
        assertThat(turns().getSessionStatus(session.id())).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        // No turn of the lead runs: the caller follows the sub-agent's turn that was answered.
        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve(open.id()))).turns().stream().findFirst())
                .contains(open.turnId());

        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(runtime.sessionService().getMessages(session.id())).last().extracting(TurnMessage::text).isEqualTo("The operator ran it.");
        // Answered once: a second answer finds nothing waiting.
        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve(open.id()))).turns().stream().findFirst()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void an_answer_to_a_background_sub_agent_names_its_turn_though_another_turn_of_the_session_runs(
            String queue, Function<Path, List<Plugin>> stores) throws Exception {
        Session session = open(stores);
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        TurnId leadTurn = turns().submit(TurnRequest.text(session.id(), "Have it run."), TurnListener.NOBODY);
        assertThat(stopped(leadTurn).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        Interruption open = turns().getOpenInterruptions(session.id()).getFirst();
        CompletableFuture<Void> leadMayAnswer = model.hold(LEADS);
        TurnId next = turns().submit(TurnRequest.text(session.id(), "And meanwhile?"), TurnListener.NOBODY);
        assertThat(turns().findUnfinishedTurn(session.id())).map(Turn::id).contains(next);

        AnswerDelivery delivery = turns().submitResume(session.id(), List.of(InterruptionAnswer.approve(open.id())));

        // The session's turn does not wait for this question: whoever followed it would hear nothing of the answered one.
        assertThat(delivery.turns()).containsExactly(open.turnId());
        leadMayAnswer.complete(null);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void the_listener_of_submit_hears_the_session_tree_with_what_the_sub_agents_its_turn_calls_say(
            String queue, Function<Path, List<Plugin>> stores) {
        Session session = open(stores);
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.")));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));
        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        List<TurnEvent> heard = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> over = new CompletableFuture<>();
        runtime.turnService().submit(TurnRequest.text(session.id(), "Have it run."), new TurnListener() {
            @Override
            public void event(TurnEvent event) {
                heard.add(event);
            }

            @Override
            public void ended(Turn turn) {
                over.complete(turn);
            }
        });
        Turn ended = over.join();

        assertThat(heard).extracting(TurnEvent::kind)
                .contains("sub_agent_started", "sub_agent_done", "tool_call_result")
                .last().isEqualTo("done");
        assertThat(heard).last().satisfies(done -> assertThat(done.as(EventType.DONE)).hasValueSatisfying(end ->
                assertThat(end.text()).isEqualTo("The operator ran it.")));
        assertThat(heard).filteredOn(event -> !event.sessionId().equals(session.id()))
                .extracting(TurnEvent::kind).containsSubsequence("sub_agent_started", "asking_llm", "sub_agent_done");
        assertThat(heard).filteredOn(TurnEvent::ofSubAgent).extracting(TurnEvent::kind).contains("asking_llm");
        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("The operator ran it.");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queues")
    void several_answers_to_one_turn_all_reach_it_and_what_waits_for_none_is_given_back(
            String queue, Function<Path, List<Plugin>> stores) throws Exception {
        Session session = open(stores);
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("c2", "bash", Map.of()))));
        model.add(LEADS, TurnMessage.assistant("Ran both."));
        TurnId turnId = turns().submit(TurnRequest.text(session.id(), "Run them."), TurnListener.NOBODY);
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(turns().getOpenInterruptions(session.id())).extracting(Interruption::id).containsExactlyInAnyOrder("c1", "c2");

        InterruptionAnswer unknown = InterruptionAnswer.approve("nothing-waits-under-this-id");
        InterruptionAnswer again = InterruptionAnswer.reject("c1", "twice");
        AnswerDelivery delivery = turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("c1"), unknown,
                InterruptionAnswer.approve("c2"), again));

        assertThat(delivery.turns()).containsExactly(turnId);
        assertThat(delivery.notDelivered()).containsExactly(new NotDelivered(unknown, Reason.NOT_WAITING),
                new NotDelivered(again, Reason.NOT_WAITING));
        assertThat(turnService.awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(turns().findTurn(turnId).orElseThrow().outcome().orElseThrow().text()).isEqualTo("Ran both.");
        assertThat(turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("c2"))))
                .isEqualTo(new AnswerDelivery(List.of(),
                        List.of(new NotDelivered(InterruptionAnswer.approve("c2"), Reason.NOT_WAITING))));
    }

    private TurnService turns() {
        return turnService;
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }

    /** The turn at its standstill. */
    private Turn stopped(ai.mindconnect.agent.loop.domain.TurnId turnId) {
        return turnService.awaitStandstill(turnId, LONG_ENOUGH);
    }
}
