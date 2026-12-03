package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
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
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnAdmission;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Following a turn: the listener hears the session tree from where the turn last stood still — from
 * its beginning for a new turn, so a follow set up after the turn was set going misses nothing — the
 * standstill completes at its end or a question the turn itself waits on, not one of a sub-agent in
 * the background, the end goes on through every wait, and a holder that follows to the standstill
 * lets the listener go there.
 */
@Timeout(30)
class TurnFollowTest {

    private static final String LEADS = "You delegate.";
    private static final String OPERATES = "You operate.";
    private static final AgentDefinition OPERATOR = new AgentDefinition("operator", "Runs commands.", OPERATES,
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of());
    private static final AgentDefinition LEAD = new AgentDefinition("lead", "Delegates.", LEADS,
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of())
            .withSubAgents(List.of("operator"));

    /** Each agent answers from a script of its own; a step may block until the test lets it go. */
    private final Map<String, Deque<Supplier<TurnMessage>>> scripts = new ConcurrentHashMap<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            String agent = request.instructions().startsWith(LEADS) ? LEADS : OPERATES;
            Supplier<TurnMessage> next;
            synchronized (scripts) {
                Deque<Supplier<TurnMessage>> script = scripts.getOrDefault(agent, new ArrayDeque<>());
                next = script.isEmpty() ? () -> TurnMessage.assistant("Done.") : script.pop();
            }
            return LlmAnswer.of(List.of(next.get()), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private final List<CompletableFuture<?>> holds = new CopyOnWriteArrayList<>();
    private SessionRuntime runtime;
    private TurnService turnService;

    private Session open() {
        return open(input -> TurnAdmission.admit(input.request()));
    }

    private Session open(ai.mindconnect.agent.session.port.out.InputGuard guard) {
        PluginRegistry registry = new DefaultPluginRegistry();
        runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .inputGuard(guard)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        turnService = registry.get(TurnService.class);
        return runtime.open(SessionSpec.of(LEAD));
    }

    /** Says the message as a new turn and follows it to its standstill, where the listener is let go. */
    private CompletableFuture<Turn> submit(SessionId sessionId, String message, SessionEventListener listener) {
        return standstill(turnService.submit(TurnRequest.text(sessionId, message)), listener);
    }

    /** Answers the turn and follows it to its next standstill, where the listener is let go. */
    private Turn answered(TurnId turnId, InterruptionAnswer answer, SessionEventListener listener) {
        turnService.resume(turnId, List.of(answer));
        return standstill(turnId, listener).join();
    }

    private CompletableFuture<Turn> standstill(TurnId turnId, SessionEventListener listener) {
        TurnFollow follow = turnService.follow(turnId, listener);
        follow.standstill().whenComplete((turn, failure) -> follow.close());
        return follow.standstill();
    }

    @AfterEach
    void close() {
        holds.forEach(hold -> hold.complete(null));
        if (runtime != null) {
            runtime.close();
        }
    }

    @Test
    void the_listener_hears_the_turn_in_order_before_the_future_completes_with_the_ended_turn() throws Exception {
        Session session = open();
        say(LEADS, TurnMessage.assistant("Hello."));
        List<String> heard = new CopyOnWriteArrayList<>();

        Turn ended = submit(session.id(), "Hi", event -> heard.add(event.kind())).get(10, TimeUnit.SECONDS);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.text()).isEqualTo("Hello.");
        assertThat(heard).contains("asking_llm").last().isEqualTo("done");
        assertThat(heard.indexOf("asking_llm")).isLessThan(heard.indexOf("done"));
    }

    @Test
    void the_listener_hears_what_a_sub_agent_does_in_its_own_session() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.")));
        say(OPERATES, TurnMessage.assistant("Ran it."));
        say(LEADS, TurnMessage.assistant("The operator ran it."));
        List<SessionEvent> heard = new CopyOnWriteArrayList<>();

        Turn ended = submit(session.id(), "Have it run.", heard::add).get(10, TimeUnit.SECONDS);

        assertThat(ended.text()).isEqualTo("The operator ran it.");
        assertThat(heard).filteredOn(event -> !event.sessionId().equals(session.id()))
                .extracting(SessionEvent::kind).contains("asking_llm", "done");
    }

    @Test
    void a_sub_agent_in_the_background_that_asks_does_not_complete_the_future() throws Exception {
        Session session = open();
        CompletableFuture<Void> operatorAsked = hold();
        say(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        say(OPERATES, call("b1", "bash", Map.of()));
        // The lead goes on only once its sub-agent waits for its answer.
        say(LEADS, () -> {
            operatorAsked.join();
            return TurnMessage.assistant("Started it.");
        });
        List<SessionEvent> heard = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> stopped = submit(session.id(), "Have it run.", event -> {
            heard.add(event);
            if (event.kind().equals("waiting") && !event.sessionId().equals(session.id())) {
                operatorAsked.complete(null);
            }
        });
        Turn turn = stopped.get(10, TimeUnit.SECONDS);

        assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.text()).isEqualTo("Started it.");
        assertThat(heard).extracting(SessionEvent::kind).containsSubsequence("waiting", "done");
    }

    @Test
    void the_turns_own_question_completes_the_future_and_lets_the_listener_go() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<SessionEvent> heard = new CopyOnWriteArrayList<>();

        Turn waiting = submit(session.id(), "Run it.", heard::add).get(10, TimeUnit.SECONDS);

        assertThat(waiting.waitsForAnswer()).isTrue();
        assertThat(waiting.text()).isEmpty();
        assertThat(heard).extracting(SessionEvent::kind).last().isEqualTo("waiting");
        // Nobody needs to answer for the subscription to end: whoever answers follows on with a listener of its own.
        int before = heard.size();
        List<String> answered = new CopyOnWriteArrayList<>();
        answered(waiting.id(), InterruptionAnswer.approve("c1"), event -> answered.add(event.kind()));
        assertThat(answered).contains("approval_resolved").last().isEqualTo("done");
        assertThat(heard).hasSize(before);
    }

    @Test
    void a_wait_answered_before_the_listener_heard_it_completes_the_future_as_the_turn_stood_at_the_wait()
            throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<String> heard = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> stopped = submit(session.id(), "Run it.", event -> {
            heard.add(event.kind());
            if (event.kind().equals("approval_requested")) {
                // Someone else answers, and the turn ends, before this listener reaches the wait.
                turnService.answer(session.id(), InterruptionAnswer.approve("c1"));
                awaitIdle(session);
            }
        });
        Turn turn = stopped.get(10, TimeUnit.SECONDS);

        assertThat(turnService.find(turn.id()).orElseThrow().status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turn.waitsForAnswer()).as("the stop as it was told, not the turn as it stands now").isTrue();
        assertThat(turn.interruptions()).extracting(asked -> asked.id()).containsExactly("c1");
        assertThat(heard).last().isEqualTo("waiting");
    }

    @Test
    void an_answer_given_where_nobody_listens_any_more_is_followed_by_a_new_listener() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        Turn waiting = runtime.run(TurnRequest.text(session.id(), "Run it."));
        List<String> heard = new CopyOnWriteArrayList<>();

        Turn ended = answered(waiting.id(), InterruptionAnswer.approve("c1"), event -> heard.add(event.kind()));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.text()).isEqualTo("Ran it.");
        assertThat(heard).contains("approval_resolved").last().isEqualTo("done");
    }

    @Test
    void a_refused_message_is_thrown_at_once_and_leaves_no_listener_behind() {
        Session session = open(input -> input.request().text().contains("password")
                ? TurnAdmission.refuse("no passwords") : TurnAdmission.admit(input.request()));
        List<String> heard = new CopyOnWriteArrayList<>();

        assertThatThrownBy(() -> submit(session.id(), "my password is x", event -> heard.add(event.kind())))
                .isInstanceOf(TurnRefusedException.class).hasMessageContaining("no passwords");

        say(LEADS, TurnMessage.assistant("Hello."));
        runtime.run(TurnRequest.text(session.id(), "Hi"));
        assertThat(heard).isEmpty();
    }

    @Test
    void a_cancelled_turn_completes_the_future_normally_with_the_cancelled_turn() throws Exception {
        Session session = open();
        CompletableFuture<Void> modelMayAnswer = hold();
        say(LEADS, () -> {
            modelMayAnswer.join();
            return TurnMessage.assistant("Too late.");
        });

        CompletableFuture<Turn> stopped = submit(session.id(), "Hi", event -> { });
        Turn running = awaitUnfinished(session);
        runtime.cancel(running.id());
        modelMayAnswer.complete(null);

        assertThat(stopped.get(10, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.CANCELLED);
    }

    @Test
    void a_turn_under_way_is_followed_from_its_beginning_to_its_first_standstill() throws Exception {
        Session session = open();
        CompletableFuture<Void> modelMayAnswer = hold();
        say(LEADS, () -> {
            modelMayAnswer.join();
            return call("c1", "bash", Map.of());
        });
        submit(session.id(), "Run it.", event -> { });
        Turn running = awaitUnfinished(session);
        List<String> heard = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> stopped = turnService.follow(running.id(), event -> heard.add(event.kind()))
                .standstill();
        modelMayAnswer.complete(null);

        assertThat(stopped.get(10, TimeUnit.SECONDS).waitsForAnswer()).isTrue();
        assertThat(heard).as("what it said before the follow was set up").containsSubsequence("asking_llm", "waiting");
        assertThat(heard).last().isEqualTo("waiting");
    }

    @Test
    void following_a_turn_that_stands_still_already_completes_at_once() throws Exception {
        Session session = open();
        say(LEADS, TurnMessage.assistant("Hello."));
        Turn ended = runtime.run(TurnRequest.text(session.id(), "Hi"));

        Turn followed = turnService.follow(ended.id(), event -> { }).standstill().get(10, TimeUnit.SECONDS);

        assertThat(followed.status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void a_follow_set_up_once_the_turn_was_answered_hears_what_it_says_from_its_wait_on() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        Turn waiting = runtime.run(TurnRequest.text(session.id(), "Run it."));
        turnService.answer(session.id(), List.of(InterruptionAnswer.approve("c1")));
        List<String> heard = new CopyOnWriteArrayList<>();

        Turn ended = turnService.follow(waiting.id(), event -> heard.add(event.kind()))
                .standstill().get(10, TimeUnit.SECONDS);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(heard).contains("approval_resolved").last().isEqualTo("done");
        assertThat(heard).as("nothing from before the wait").doesNotContain("approval_requested", "waiting");
    }

    @Test
    void the_end_of_a_follow_goes_on_through_a_wait_answered_elsewhere_and_lets_the_listener_go_there() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<String> heard = new CopyOnWriteArrayList<>();

        TurnFollow follow = turnService.follow(
                turnService.submit(ai.mindconnect.agent.session.domain.TurnRequest.text(session.id(), "Run it.")),
                event -> heard.add(event.kind()));
        assertThat(follow.standstill().get(10, TimeUnit.SECONDS).waitsForAnswer()).isTrue();
        assertThat(follow.end()).as("a wait is no end").isNotDone();
        turnService.answer(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertThat(follow.end().get(10, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(heard).containsSubsequence("waiting", "approval_resolved", "done");
        int before = heard.size();
        say(LEADS, TurnMessage.assistant("Again."));
        runtime.run(TurnRequest.text(session.id(), "Once more."));
        assertThat(heard).as("let go at the end").hasSize(before);
    }

    @Test
    void a_follow_that_is_closed_lets_go_of_its_listener_and_fails_what_has_not_completed() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<String> heard = new CopyOnWriteArrayList<>();
        TurnFollow follow = turnService.follow(
                turnService.submit(ai.mindconnect.agent.session.domain.TurnRequest.text(session.id(), "Run it.")),
                event -> heard.add(event.kind()));
        follow.standstill().get(10, TimeUnit.SECONDS);

        follow.close();
        int before = heard.size();
        turnService.answer(session.id(), List.of(InterruptionAnswer.approve("c1")));
        awaitIdle(session);

        assertThat(heard).as("nothing heard after the holder let go").hasSize(before);
        assertThatThrownBy(() -> follow.end().get(1, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void closing_the_runtime_lets_go_of_the_listener_of_a_turn_that_has_not_ended() throws Exception {
        Session session = open();
        CompletableFuture<Void> modelMayAnswer = hold();
        say(LEADS, () -> {
            modelMayAnswer.join();
            return TurnMessage.assistant("Too late.");
        });
        List<String> heard = new CopyOnWriteArrayList<>();
        BlockingQueue<Turn> ends = new LinkedBlockingQueue<>();
        runtime.runAsync(TurnRequest.text(session.id(), "Hi"), new TurnListener() {
            @Override
            public void event(SessionEvent event) {
                heard.add(event.kind());
            }

            @Override
            public void ended(Turn turn) {
                ends.add(turn);
            }
        });
        awaitHeard(heard, "asking_llm");

        runtime.close();
        runtime = null;
        int before = heard.size();
        modelMayAnswer.complete(null);

        assertThat(ends.poll(300, TimeUnit.MILLISECONDS)).as("no end is told after the runtime closed").isNull();
        assertThat(heard).hasSize(before);
    }

    private void awaitIdle(Session session) {
        turnService.awaitIdle(session.id(), Duration.ofSeconds(10));
    }

    private Turn awaitUnfinished(Session session) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if (turnService.unfinishedTurn(session.id()).isPresent()) {
                return turnService.unfinishedTurn(session.id()).get();
            }
            Thread.sleep(25);
        }
        throw new AssertionError("no turn runs");
    }

    private static void awaitHeard(List<String> heard, String kind) {
        try {
            for (int i = 0; i < 200 && !heard.contains(kind); i++) {
                Thread.sleep(25);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertThat(heard).contains(kind);
    }

    private CompletableFuture<Void> hold() {
        CompletableFuture<Void> hold = new CompletableFuture<>();
        holds.add(hold);
        return hold;
    }

    private void say(String agent, TurnMessage answer) {
        say(agent, () -> answer);
    }

    private void say(String agent, Supplier<TurnMessage> answer) {
        synchronized (scripts) {
            scripts.computeIfAbsent(agent, key -> new ArrayDeque<>()).add(answer);
        }
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }
}
