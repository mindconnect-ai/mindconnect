package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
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
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SubscribedSession;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;

/**
 * Starting with a listener subscribed first: the listener hears the session tree from the start,
 * the future completes at the turn's first standstill — its end, or a question the turn itself
 * waits on, not one of a sub-agent in the background — and the listener is let go once the turn
 * is over.
 */
@Timeout(30)
class SubscribedStartTest {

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
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
            String agent = request.instructions().startsWith(LEADS) ? LEADS : OPERATES;
            Supplier<TurnMessage> next;
            synchronized (scripts) {
                Deque<Supplier<TurnMessage>> script = scripts.getOrDefault(agent, new ArrayDeque<>());
                next = script.isEmpty() ? () -> TurnMessage.assistant("Done.") : script.pop();
            }
            return LlmAnswer.of(List.of(next.get()), Usage.of(10, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    };
    private final List<CompletableFuture<?>> holds = new CopyOnWriteArrayList<>();
    private SessionRuntime runtime;

    private Session open() {
        return open(input -> TurnAdmission.admit(input.request()));
    }

    private Session open(ai.mindconnect.agent.session.port.out.InputGuard guard) {
        runtime = new SessionRuntimeBuilder().modelGateway(model)
                .agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .inputGuard(guard)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        return runtime.openSession(LEAD);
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

        Turn ended = runtime.submit(session.id(), "Hi", event -> heard.add(event.kind())).get(10, TimeUnit.SECONDS);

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

        Turn ended = runtime.submit(session.id(), "Have it run.", heard::add).get(10, TimeUnit.SECONDS);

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

        CompletableFuture<Turn> stopped = runtime.submit(session.id(), "Have it run.", event -> {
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

        Turn waiting = runtime.submit(session.id(), "Run it.", heard::add).get(10, TimeUnit.SECONDS);

        assertThat(waiting.waitsForAnswer()).isTrue();
        assertThat(waiting.text()).isEmpty();
        assertThat(heard).extracting(SessionEvent::kind).last().isEqualTo("waiting");
        // Nobody needs to answer for the subscription to end: whoever answers follows on with submitAnswer.
        int before = heard.size();
        List<String> answered = new CopyOnWriteArrayList<>();
        runtime.submitAnswer(waiting.id(), List.of(InterruptionAnswer.approve("c1")), event -> answered.add(event.kind()))
                .get(10, TimeUnit.SECONDS);
        assertThat(answered).contains("approval_resolved").last().isEqualTo("done");
        assertThat(heard).hasSize(before);
    }

    @Test
    void an_answer_given_where_nobody_listens_any_more_is_followed_by_a_new_listener() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        Turn waiting = runtime.start(session.id(), "Run it.");
        List<String> heard = new CopyOnWriteArrayList<>();

        Turn ended = runtime.submitAnswer(waiting.id(), List.of(InterruptionAnswer.approve("c1")),
                event -> heard.add(event.kind())).get(10, TimeUnit.SECONDS);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.text()).isEqualTo("Ran it.");
        assertThat(heard).contains("approval_resolved").last().isEqualTo("done");
    }

    @Test
    void a_refused_message_is_thrown_at_once_and_leaves_no_listener_behind() {
        Session session = open(input -> input.request().text().contains("password")
                ? TurnAdmission.refuse("no passwords") : TurnAdmission.admit(input.request()));
        List<String> heard = new CopyOnWriteArrayList<>();

        assertThatThrownBy(() -> runtime.submit(session.id(), "my password is x", event -> heard.add(event.kind())))
                .isInstanceOf(TurnRefusedException.class).hasMessageContaining("no passwords");

        say(LEADS, TurnMessage.assistant("Hello."));
        runtime.start(session.id(), "Hi");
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

        CompletableFuture<Turn> stopped = runtime.submit(session.id(), "Hi", event -> { });
        Turn running = awaitUnfinished(session);
        runtime.cancel(running.id());
        modelMayAnswer.complete(null);

        assertThat(stopped.get(10, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.CANCELLED);
    }

    @Test
    void a_session_opened_with_a_listener_is_heard_from_its_first_turn_until_the_subscription_is_closed() {
        open();
        say(LEADS, TurnMessage.assistant("Hello."));
        List<String> heard = new CopyOnWriteArrayList<>();

        SubscribedSession opened = runtime.openSession(SessionSpec.of(LEAD), event -> heard.add(event.kind()));
        runtime.start(opened.session().id(), "Hi");
        awaitHeard(heard, "done");
        opened.subscription().close();
        int before = heard.size();
        runtime.start(opened.session().id(), "Again");

        assertThat(heard.subList(0, before)).contains("asking_llm", "done");
        assertThat(heard).hasSize(before);
    }

    @Test
    void a_turn_under_way_is_followed_from_now_to_its_first_standstill() throws Exception {
        Session session = open();
        CompletableFuture<Void> modelMayAnswer = hold();
        say(LEADS, () -> {
            modelMayAnswer.join();
            return call("c1", "bash", Map.of());
        });
        runtime.submit(session.id(), "Run it.", event -> { });
        Turn running = awaitUnfinished(session);
        List<String> heard = new CopyOnWriteArrayList<>();

        CompletableFuture<Turn> stopped = new SubscribedStarter(runtime.sessionService(), runtime.turnService())
                .follow(running.id(), event -> heard.add(event.kind()));
        modelMayAnswer.complete(null);

        assertThat(stopped.get(10, TimeUnit.SECONDS).waitsForAnswer()).isTrue();
        assertThat(heard).last().isEqualTo("waiting");
    }

    @Test
    void following_a_turn_that_stands_still_already_completes_at_once() throws Exception {
        Session session = open();
        say(LEADS, TurnMessage.assistant("Hello."));
        Turn ended = runtime.start(session.id(), "Hi");

        Turn followed = new SubscribedStarter(runtime.sessionService(), runtime.turnService())
                .follow(ended.id(), event -> { }).get(10, TimeUnit.SECONDS);

        assertThat(followed.status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void a_follow_to_the_end_goes_on_through_the_wait_for_an_answer_given_elsewhere() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<String> heard = new CopyOnWriteArrayList<>();
        SubscribedStarter starter = new SubscribedStarter(runtime.sessionService(), runtime.turnService());

        CompletableFuture<Turn> ended = starter.followToEnd(session.id(), event -> heard.add(event.kind()),
                () -> java.util.Optional.of(runtime.turnService().submit(
                        ai.mindconnect.agent.session.domain.TurnRequest.text(session.id(), "Run it.")))).orElseThrow();
        awaitHeard(heard, "waiting");
        assertThat(ended).as("a wait is no end").isNotDone();
        runtime.turnService().answer(session.id(), InterruptionAnswer.approve("c1"));

        assertThat(ended.get(10, TimeUnit.SECONDS).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(heard).containsSubsequence("waiting", "approval_resolved", "done");
    }

    @Test
    void a_follow_to_the_end_that_the_host_drops_lets_go_of_its_listener() throws Exception {
        Session session = open();
        say(LEADS, call("c1", "bash", Map.of()));
        say(LEADS, TurnMessage.assistant("Ran it."));
        List<String> heard = new CopyOnWriteArrayList<>();
        SubscribedStarter starter = new SubscribedStarter(runtime.sessionService(), runtime.turnService());

        CompletableFuture<Turn> ended = starter.followToEnd(session.id(), event -> heard.add(event.kind()),
                () -> java.util.Optional.of(runtime.turnService().submit(
                        ai.mindconnect.agent.session.domain.TurnRequest.text(session.id(), "Run it.")))).orElseThrow();
        awaitHeard(heard, "waiting");
        ended.cancel(false);
        int before = heard.size();
        runtime.turnService().answer(session.id(), InterruptionAnswer.approve("c1"));
        runtime.awaitIdle(session.id(), java.time.Duration.ofSeconds(10));

        assertThat(heard).as("nothing heard after the host let go").hasSize(before);
    }

    @Test
    void closing_the_runtime_fails_a_future_that_has_not_completed() {
        Session session = open();
        CompletableFuture<Void> modelMayAnswer = hold();
        say(LEADS, () -> {
            modelMayAnswer.join();
            return TurnMessage.assistant("Too late.");
        });

        CompletableFuture<Turn> stopped = runtime.submit(session.id(), "Hi", event -> { });
        runtime.close();
        runtime = null;

        assertThatThrownBy(() -> stopped.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(IllegalStateException.class);
    }

    private Turn awaitUnfinished(Session session) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if (runtime.unfinishedTurn(session.id()).isPresent()) {
                return runtime.unfinishedTurn(session.id()).get();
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
        return TurnMessage.toolCalls(List.of(new ToolCall(callId, toolName, arguments)));
    }
}
