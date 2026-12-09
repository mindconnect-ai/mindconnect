package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Who hears what, on the real runtime. A session's listener hears its whole tree: the lifecycle of
 * its sessions, every turn's events and pieces, and for every turn of the tree — a sub-agent's in
 * the background too — that it waits and that it ended. A turn's listener hears that turn and the
 * sub-agents it waits for, and the stops of that turn alone.
 */
@Timeout(30)
class SessionListenerTest {

    private static final String LEADS = "You lead.";
    private static final String OPERATES = "You operate.";
    private static final String NAMES = "You name conversations.";
    private static final AgentDefinition LEAD = AgentDefinition.builder()
            .name("lead")
            .description("Delegates.")
            .instructions(LEADS)
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .subAgents(List.of("operator"))
            .build();
    private static final AgentDefinition OPERATOR = AgentDefinition.builder()
            .name("operator")
            .description("Runs commands.")
            .instructions(OPERATES)
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash"), ToolBinding.of("ask_user")))
            .maxRounds(5)
            .build();
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(10);

    private final ScriptedModel operator = new ScriptedModel();
    private final ScriptedModel titles = new ScriptedModel().alwaysAnswer("A title");
    private final ScriptedModel model = new ScriptedModel().forAgent(OPERATES, operator).forAgent(NAMES, titles);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRecording recording = new SessionRecording();
    private SessionRuntime runtime;

    private Session open(ModelGateway gateway, boolean withTitles) {
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().registry(registry).modelGateway(gateway)
                .agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"));
        runtime = (withTitles ? builder : builder.without(SessionTitleGeneratorPlugin.class)).build();
        Session session = runtime.sessionService().open(SessionSpec.of(LEAD));
        runtime.sessionService().listen(session.id(), recording);
        return session;
    }

    private Session open() {
        return open(model, false);
    }

    @AfterEach
    void close() {
        if (runtime != null) {
            runtime.close();
        }
    }

    @Test
    void a_session_listener_is_told_that_a_background_sub_agents_turn_waits_while_the_lead_is_idle_and_that_it_ended()
            throws Exception {
        Session lead = open();
        CompletableFuture<Void> operatorMayAsk = new CompletableFuture<>();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                .answer("Started it.");
        operator.hold(operatorMayAsk).callTool("b1", "bash", Map.of());

        Turn leadTurn = runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run."));
        assertThat(leadTurn.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService().findUnfinishedTurn(lead.id())).as("no turn of the lead is under way").isEmpty();
        operatorMayAsk.complete(null);

        await(() -> !recording.waits.isEmpty());
        Turn waiting = recording.waits.getFirst();
        assertThat(waiting.sessionId()).as("the sub-agent's own session").isNotEqualTo(lead.id());
        assertThat(waiting.parentId()).as("a turn in the background has no parent turn").isEmpty();
        assertThat(waiting.interruptions()).singleElement().satisfies(asked -> {
            assertThat(asked.id()).isEqualTo("b1");
            assertThat(asked.toolApproval()).isPresent();
        });
        // The session at the top of the tree is the one whose status says so.
        await(() -> statuses().contains(SessionStatus.NEEDS_APPROVAL));
        assertThat(recording.lifecycle).contains(
                new SessionLifecycleEvent.StatusChanged(lead.id(), SessionStatus.NEEDS_APPROVAL));

        operator.answer("Ran it.");
        model.answer("Noted.");
        Turn ended = runtime.turnService().resume(waiting.id(), InterruptionAnswer.approve("b1"));

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        await(() -> statuses().getLast() == SessionStatus.IDLE && recording.ends.size() == 3);
        assertThat(recording.waits).as("told once that it waits").hasSize(1);
        // The lead's turn, the sub-agent's, and the lead's turn that takes the sub-agent's report: once each.
        assertThat(recording.ends).extracting(Turn::id).doesNotHaveDuplicates()
                .contains(leadTurn.id(), waiting.id());
        assertThat(statuses()).filteredOn(SessionStatus.NEEDS_APPROVAL::equals).hasSize(1);
        assertThat(recording.lifecycle).filteredOn(SessionLifecycleEvent.StatusChanged.class::isInstance)
                .allMatch(changed -> changed.sessionId().equals(lead.id()));
    }

    @Test
    void a_session_listener_is_told_busy_and_idle_once_each_around_a_plain_turn() throws Exception {
        Session session = open();
        model.answer("Hello.");

        runtime.turnService().run(TurnRequest.text(session.id(), "Hi."));

        await(() -> statuses().contains(SessionStatus.IDLE));
        assertThat(statuses()).containsExactly(SessionStatus.BUSY, SessionStatus.IDLE);
        assertThat(turnService().getSessionStatus(session.id())).isEqualTo(SessionStatus.IDLE);
    }

    @Test
    void a_question_shows_at_once_though_work_goes_on_elsewhere_in_the_tree_and_an_approval_outweighs_another_question()
            throws Exception {
        Session lead = open();
        CompletableFuture<Void> leadMayGoOn = new CompletableFuture<>();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                .hold(leadMayGoOn).callTool("c1", "bash", Map.of())
                .answer("Ran mine.");
        operator.callTool("q1", "ask_user", Map.of("question", "Which one?")).answer("That one, then.");
        TurnId leadTurn = turnService().submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);

        // The lead's turn is held in its model call: the tree works, and the sub-agent's question shows at once.
        await(() -> turnService().getOpenInterruptions(lead.id()).stream().map(asked -> asked.id()).toList().equals(List.of("q1")));
        assertThat(turnService().getSessionStatus(lead.id())).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThat(turnService().findTurn(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.RUNNING);
        await(() -> statuses().contains(SessionStatus.NEEDS_INPUT));

        leadMayGoOn.complete(null);
        // Nothing works any more: the wait ends with all that is asked, the approval first.
        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(turnService().getOpenInterruptions(lead.id())).extracting(asked -> asked.id())
                .containsExactlyInAnyOrder("c1", "q1");

        model.alwaysAnswer("Noted.");
        runtime.turnService().resume(leadTurn, InterruptionAnswer.approve("c1"));
        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.NEEDS_INPUT);
        turnService().submitResume(lead.id(), List.of(InterruptionAnswer.text("q1", "The second."))).turns().stream().findFirst();

        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        await(() -> statuses().getLast() == SessionStatus.IDLE);
        assertThat(statuses()).containsExactly(SessionStatus.BUSY, SessionStatus.NEEDS_INPUT,
                SessionStatus.NEEDS_APPROVAL, SessionStatus.NEEDS_INPUT, SessionStatus.BUSY, SessionStatus.IDLE);
    }

    @Test
    void a_question_answered_while_work_goes_on_elsewhere_in_the_tree_leaves_the_tree_busy() throws Exception {
        Session lead = open();
        CompletableFuture<Void> leadMayGoOn = new CompletableFuture<>();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                .hold(leadMayGoOn).answer("Started it.");
        operator.callTool("q1", "ask_user", Map.of("question", "Which one?")).answer("That one, then.");
        TurnId leadTurn = turnService().submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);

        await(() -> statuses().contains(SessionStatus.NEEDS_INPUT));
        assertThat(turnService().findTurn(leadTurn).orElseThrow().status()).isEqualTo(TurnStatus.RUNNING);

        turnService().submitResume(lead.id(), List.of(InterruptionAnswer.text("q1", "The second.")));
        assertThat(turnService().getSessionStatus(lead.id())).isEqualTo(SessionStatus.BUSY);
        await(() -> statuses().getLast() == SessionStatus.BUSY);

        model.alwaysAnswer("Noted.");
        leadMayGoOn.complete(null);
        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        await(() -> statuses().getLast() == SessionStatus.IDLE);
        assertThat(statuses()).containsExactly(SessionStatus.BUSY, SessionStatus.NEEDS_INPUT, SessionStatus.BUSY,
                SessionStatus.IDLE);
    }

    @Test
    void a_session_listener_hears_a_sub_agents_session_opened_and_its_session_renamed_when_a_title_is_found()
            throws Exception {
        Session lead = open(model, true);
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("It ran.");
        operator.answer("Ran it.");

        runtime.turnService().run(TurnRequest.text(lead.id(), "Have it run."));

        await(() -> recording.lifecycle.stream().anyMatch(SessionLifecycleEvent.Renamed.class::isInstance));
        assertThat(recording.lifecycle).filteredOn(SessionLifecycleEvent.Opened.class::isInstance)
                .singleElement().satisfies(opened -> {
                    Session child = ((SessionLifecycleEvent.Opened) opened).session();
                    assertThat(child.parentId()).contains(lead.id());
                    assertThat(child.agent().name()).isEqualTo("operator");
                });
        assertThat(recording.lifecycle).filteredOn(SessionLifecycleEvent.Renamed.class::isInstance)
                .containsExactly(new SessionLifecycleEvent.Renamed(lead.id(), "A title"));
        assertThat(recording.events).as("a title is no event of a turn").allMatch(event -> event.turnId().isPresent());
    }

    @Test
    void when_a_foreground_sub_agent_asks_a_session_listener_is_told_waiting_for_the_sub_agents_turn_and_for_the_submitted_turn_above_it_and_a_turn_listener_for_its_turn_alone()
            throws Exception {
        Session lead = open();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.")).answer("It ran.");
        operator.callTool("b1", "bash", Map.of()).answer("Ran it.");
        SessionRecording ofTurn = new SessionRecording();

        TurnId leadTurn = runtime.turnService().submit(TurnRequest.text(lead.id(), "Have it run."), ofTurn);

        await(() -> recording.waits.size() == 2 && ofTurn.waits.size() == 1);
        Turn subAgentWaiting = recording.waits.getFirst();
        assertThat(subAgentWaiting.parentId()).contains(leadTurn);
        assertThat(recording.waits.getLast().id()).isEqualTo(leadTurn);
        assertThat(recording.waits).allSatisfy(waiting ->
                assertThat(waiting.interruptions()).extracting(asked -> asked.id()).containsExactly("b1"));
        assertThat(ofTurn.waits).extracting(Turn::id).containsExactly(leadTurn);

        runtime.turnService().submitResume(leadTurn, List.of(InterruptionAnswer.approve("b1")));

        await(() -> recording.ends.size() == 2 && ofTurn.ends.size() == 1);
        assertThat(turnService().awaitIdle(lead.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(recording.ends).extracting(Turn::id).containsExactly(subAgentWaiting.id(), leadTurn);
        assertThat(ofTurn.ends).extracting(Turn::id).containsExactly(leadTurn);
        assertThat(recording.waits).as("once for each turn at that stop").hasSize(2);
        assertThat(ofTurn.waits).hasSize(1);
        // What the sub-agent does is heard on the turn above it, marked as a sub-agent's.
        assertThat(ofTurn.events).filteredOn(TurnEvent::ofSubAgent).extracting(TurnEvent::kind)
                .contains("asking_llm", "approval_requested", "done");
    }

    @Test
    void a_turn_listener_hears_of_a_background_sub_agent_only_that_it_started_and_is_done() throws Exception {
        Session lead = open();
        CompletableFuture<Void> subAgentDone = new CompletableFuture<>();
        model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                .hold(subAgentDone).streamAnswer("Started it and saw it end.")
                // The sub-agent's report reaches the lead's turn as a message it reads before it ends.
                .alwaysAnswer("Noted.");
        operator.streamAnswer("Ran it all.");
        SessionRecording ofTurn = new SessionRecording();

        TurnId leadTurn = runtime.turnService().submit(TurnRequest.text(lead.id(), "Have it run."), ofTurn);
        // The lead's turn goes on once the sub-agent's turn is over, which the session's listener is told.
        await(() -> recording.ends.stream().anyMatch(ended -> !ended.id().equals(leadTurn)));
        subAgentDone.complete(null);
        await(() -> !ofTurn.ends.isEmpty());

        assertThat(ofTurn.events).filteredOn(event -> !event.turnId().orElseThrow().equals(leadTurn))
                .extracting(TurnEvent::kind).containsExactly("sub_agent_started", "sub_agent_done");
        assertThat(ofTurn.deltas).isNotEmpty().allMatch(delta -> delta.turnId().equals(leadTurn));
        assertThat(ofTurn.ends).extracting(Turn::id).containsExactly(leadTurn);
        // The session's listener hears the sub-agent's turn itself, its pieces included.
        assertThat(recording.deltas).anyMatch(delta -> !delta.turnId().equals(leadTurn));
        assertThat(recording.events).filteredOn(event -> !event.sessionId().equals(lead.id()))
                .extracting(TurnEvent::kind).contains("asking_llm", "message", "done");
    }

    @Test
    void text_and_thinking_are_told_as_pieces_and_never_as_events_and_a_listener_without_pieces_still_gets_the_whole_message()
            throws Exception {
        // Thinks aloud before it writes its answer, as a model that streams both does.
        ModelGateway thinking = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                events.onEvent(new TurnStreamEvent.Thinking("Greet back."));
                return model.ask(requestId, sessionId, prompt, events, cancelRequested);
            }

            @Override
            public void cancel(TurnId requestId) {
                model.cancel(requestId);
            }
        };
        Session session = open(thinking, false);
        model.streamAnswer("Hello there, Ada.");
        List<TurnEvent> coarse = new CopyOnWriteArrayList<>();
        CompletableFuture<Turn> over = new CompletableFuture<>();
        TurnListener withoutPieces = new TurnListener() {
            @Override
            public void event(TurnEvent event) {
                coarse.add(event);
            }

            @Override
            public void ended(Turn turn) {
                over.complete(turn);
            }
        };

        TurnId turnId = runtime.turnService().submit(TurnRequest.text(session.id(), "Hi."), withoutPieces);
        over.get(10, TimeUnit.SECONDS);
        await(() -> recording.ends.size() == 1);

        assertThat(recording.deltas).allMatch(delta -> delta.turnId().equals(turnId) && !delta.ofSubAgent());
        assertThat(recording.deltas).first().isEqualTo(
                new TurnDelta(TurnDelta.Kind.THINKING, session.id(), turnId, Optional.empty(), "Greet back."));
        assertThat(recording.deltas).filteredOn(delta -> delta.kind() == TurnDelta.Kind.TEXT)
                .extracting(TurnDelta::text).hasSizeGreaterThan(1)
                .satisfies(pieces -> assertThat(String.join("", pieces)).isEqualTo("Hello there, Ada."));
        for (List<TurnEvent> heard : List.of(recording.events, coarse)) {
            assertThat(heard).extracting(TurnEvent::kind).doesNotContain("text_delta", "thinking");
            assertThat(heard).filteredOn(event -> event.is(EventType.MESSAGE_WRITTEN))
                    .extracting(event -> event.as(EventType.MESSAGE_WRITTEN).orElseThrow().message().text())
                    .contains("Hello there, Ada.");
        }
    }

    @Test
    void every_event_and_piece_up_to_a_stop_is_told_before_that_the_turn_waits_or_ended_and_each_end_once()
            throws Exception {
        Session session = open();
        model.callTool("c1", "bash", Map.of()).streamAnswer("Ran it for you.");

        Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Run it."));
        assertThat(waiting.waitsForAnswer()).isTrue();
        runtime.turnService().resume(waiting.id(), InterruptionAnswer.approve("c1"));
        await(() -> !recording.ends.isEmpty());
        assertThat(turnService().awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        await(() -> statuses().getLast() == SessionStatus.IDLE);

        String turn = waiting.id().value();
        List<String> ofTurn = recording.told.stream().filter(line -> !line.startsWith("session ")).toList();
        assertThat(ofTurn).containsSubsequence("event asking_llm", "event approval_requested", "event waiting",
                "waiting " + turn, "event approval_resolved", "event tool_call_result", "delta TEXT", "event message",
                "event done", "ended " + turn);
        assertThat(ofTurn.indexOf("waiting " + turn)).as("right after the event of its stop")
                .isEqualTo(ofTurn.indexOf("event waiting") + 1);
        assertThat(ofTurn).as("nothing of the turn after its end").last().isEqualTo("ended " + turn);
        assertThat(ofTurn.get(ofTurn.size() - 2)).isEqualTo("event done");
        assertThat(ofTurn).filteredOn(line -> line.startsWith("waiting ")).hasSize(1);
        assertThat(ofTurn).filteredOn(line -> line.startsWith("ended ")).hasSize(1);
        assertThat(statuses()).containsExactly(SessionStatus.BUSY, SessionStatus.NEEDS_APPROVAL,
                SessionStatus.BUSY, SessionStatus.IDLE);
    }

    private List<SessionStatus> statuses() {
        return recording.lifecycle.stream()
                .filter(SessionLifecycleEvent.StatusChanged.class::isInstance)
                .map(changed -> ((SessionLifecycleEvent.StatusChanged) changed).status()).toList();
    }

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
