package ai.mindconnect.agent.session.taskqueue;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptPlugin;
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
import ai.mindconnect.agent.loop.domain.TurnId;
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
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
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
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * {@code run_agent} with {@code background}: the lead goes on at once, and the sub-agent's
 * answer arrives in the lead's session when it has one. The sub-agent asks for an approval of
 * {@code bash} first, which holds it for as long as a test needs it to run.
 */
class BackgroundSubAgentTest {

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
    private static final AgentDefinition OPERATOR = AgentDefinition.builder()
            .name("operator")
            .description("Runs commands.")
            .instructions(OPERATES)
            .model("any")
            .toolBindings(ToolBinding.allOf("bash"))
            .maxRounds(5)
            .build();
    private static final AgentDefinition BOSS = AgentDefinition.builder()
            .name("boss")
            .description("Delegates.")
            .instructions(LEADS)
            .model("any")
            .toolBindings(ToolBinding.allOf("bash"))
            .maxRounds(5)
            .subAgents(List.of("operator"))
            .build();
    private static final String REPORT = "[sub-agent session operator-1]\n\nRan it.";

    private final ScriptedGateway model = new ScriptedGateway();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private SessionService sessions;
    private TurnService turns;
    private Session lead;

    @BeforeEach
    void assemble_the_runtime() {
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
        registry.contribute(SessionToolResolver.class, SessionToolResolver.of(ToolResolver.of(List.of(bash()))));
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        registry.contribute(PermissionRuleSource.class, any -> List.of(new PermissionRule("bash", PermissionEffect.ASK)));
        registry.start();
        registry.startWork();
        sessions = registry.get(SessionService.class);
        turns = registry.get(TurnService.class);
        lead = sessions.open(SessionSpec.of(UserId.of("ada"), BOSS));
    }

    @AfterEach
    void stop() {
        queue.close();
        registry.close();
    }

    @Test
    void the_call_returns_at_once_and_the_answer_arrives_as_a_new_turn_of_the_lead() throws InterruptedException {
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        // The sub-agent's turn has not ended: a message for it is steered into it, and the call does not wait.
        model.add(LEADS, call("c2", "send_to_agent", Map.of("session", "operator-1", "message", "Use -v.")));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);
        Turn ended = awaitRest(leadTurn);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(toolResults(leadTurn)).containsExactly(
                "[sub-agent session operator-1]\n\nStarted in the background. Its answer arrives as a message when "
                        + "it finishes; use send_to_agent with that name to add instructions meanwhile.",
                "[sub-agent session operator-1]\n\nThe message was delivered into the running turn of sub-agent "
                        + "operator; its result comes with the call that started that turn.");
        // The sub-agent's approval is asked on its own turn, not on the lead's.
        Turn background = awaitRest(backgroundTurn());
        assertThat(background.status()).isEqualTo(TurnStatus.INTERRUPTED);
        assertThat(ended.interruptions()).isEmpty();

        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        turns.submitResume(background.id(), List.of(InterruptionAnswer.approve(background.interruptions().get(0).id())));

        await(() -> model.requests.stream().anyMatch(request -> request.instructions().startsWith(LEADS)
                && request.history().getLast().text().equals(REPORT)));
        assertThat(awaitRest(background.id()).status()).isEqualTo(TurnStatus.COMPLETED);
        LlmPrompt reported = model.requests.getLast();
        assertThat(reported.history()).extracting(TurnMessage::text)
                .containsSubsequence("Have it run.", "Started it.", REPORT);
    }

    @Test
    void an_answer_that_comes_while_the_lead_turn_runs_is_steered_into_it() throws InterruptedException {
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        // The lead asks for an approval of its own, which holds its turn until the sub-agent is done.
        model.add(LEADS, call("c2", "bash", Map.of()));
        model.add(LEADS, TurnMessage.assistant("Both ran."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it run, and run it yourself."), TurnListener.NOBODY);
        Turn waiting = awaitRest(leadTurn);
        assertThat(waiting.status()).isEqualTo(TurnStatus.INTERRUPTED);
        Turn background = awaitRest(backgroundTurn());
        turns.submitResume(background.id(), List.of(InterruptionAnswer.approve(background.interruptions().get(0).id())));
        await(() -> turns.getWaitingMessages(lead.id()).stream().anyMatch(message -> message.text().equals(REPORT)));

        turns.submitResume(leadTurn, List.of(InterruptionAnswer.approve(waiting.interruptions().get(0).id())));
        Turn ended = awaitRest(leadTurn);

        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Both ran.");
        assertThat(turns.getMessages(ended.sessionId(), leadTurn)).extracting(TurnMessage::text).contains(REPORT);
        assertThat(turns.findUnfinishedTurn(lead.id())).isEmpty();
    }

    @Test
    void a_background_turn_that_ends_without_an_answer_is_reported_as_an_error() throws InterruptedException {
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(LEADS, TurnMessage.assistant("The operator did not get through."));
        model.add(OPERATES, call("b1", "bash", Map.of()));

        assertThat(awaitRest(turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY)).status())
                .isEqualTo(TurnStatus.COMPLETED);
        Turn background = awaitRest(backgroundTurn());
        // The lead's turn has ended, and with it nothing of the sub-agent's.
        assertThat(background.status()).isEqualTo(TurnStatus.INTERRUPTED);
        turns.cancel(background.id());

        String error = "[sub-agent session operator-1]\n\nError: the agent did not finish its task (CANCELLED)";
        await(() -> model.requests.stream().anyMatch(request -> request.instructions().startsWith(LEADS)
                && request.history().getLast().text().equals(error)));
    }

    @Test
    void the_start_and_the_end_of_a_background_sub_agent_are_heard_on_the_lead_once_each_in_order()
            throws InterruptedException {
        List<TurnEvent> tree = new CopyOnWriteArrayList<>();
        sessions.listen(lead.id(), SessionRecording.ofEvents(tree::add));
        model.add(LEADS, call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true)));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(LEADS, TurnMessage.assistant("The operator ran it."));
        model.add(OPERATES, call("b1", "bash", Map.of()));
        model.add(OPERATES, TurnMessage.assistant("Ran it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it run."), TurnListener.NOBODY);
        awaitRest(leadTurn);
        Turn background = awaitRest(backgroundTurn());
        // Started while the sub-agent waits for its approval; nothing of its end yet.
        await(() -> subAgentEvents(tree).size() == 1);
        assertThat(subAgentEvents(tree)).singleElement().satisfies(started -> {
            assertThat(started.is(EventType.SUB_AGENT_STARTED)).isTrue();
            assertThat(started.details()).containsEntry("agentName", "operator");
            assertThat(started.turnId()).contains(background.id());
            assertThat(started.parentTurnId()).contains(leadTurn);
        });

        turns.submitResume(background.id(), List.of(InterruptionAnswer.approve(background.interruptions().get(0).id())));
        assertThat(awaitRest(background.id()).status()).isEqualTo(TurnStatus.COMPLETED);
        await(() -> subAgentEvents(tree).size() == 2);

        assertThat(subAgentEvents(tree)).extracting(TurnEvent::kind)
                .containsExactly("sub_agent_started", "sub_agent_done");
        TurnEvent done = subAgentEvents(tree).get(1);
        assertThat(done.details()).containsEntry("agentName", "operator").containsEntry("text", "Ran it.");
        assertThat(done.turnId()).contains(background.id());
        assertThat(done.parentTurnId()).contains(leadTurn);
        // A replayed stream, as the REST API's session stream reads it, shows both under the lead's turn.
        List<SessionEventHub.Numbered<TurnEvent>> replayed = new CopyOnWriteArrayList<>();
        registry.get(SessionEventHub.class).replay(lead.id(), 0, numbered -> {
            if (numbered.told().is(EventType.SUB_AGENT_STARTED) || numbered.told().is(EventType.SUB_AGENT_DONE)) {
                replayed.add(numbered);
            }
        }, piece -> { });
        await(() -> replayed.size() == 2);
        assertThat(replayed).extracting(SessionEventHub.Numbered::submittedTurn).containsExactly(leadTurn, leadTurn);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The turn of the lead's sub-agent session operator-1 that has not ended. */
    private TurnId backgroundTurn() throws InterruptedException {
        Session child = registry.get(ChildSessionFactory.class).subAgentSession("operator-1", lead);
        await(() -> turns.findUnfinishedTurn(child.id()).isPresent());
        return turns.findUnfinishedTurn(child.id()).orElseThrow().id();
    }

    /** Waits until the turn stands still: ended, or interrupted and waiting for an answer. */
    private Turn awaitRest(TurnId turnId) throws InterruptedException {
        await(() -> {
            Turn turn = turns.findTurn(turnId).orElseThrow();
            return turn.status().isFinal() || turn.status() == TurnStatus.INTERRUPTED;
        });
        return turns.findTurn(turnId).orElseThrow();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private static List<TurnEvent> subAgentEvents(List<TurnEvent> heard) {
        return heard.stream()
                .filter(event -> event.is(EventType.SUB_AGENT_STARTED) || event.is(EventType.SUB_AGENT_DONE))
                .toList();
    }

    private List<String> toolResults(TurnId turnId) {
        return turns.getMessages(turns.findTurn(turnId).orElseThrow().sessionId(), turnId).stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .map(TurnMessage::text)
                .toList();
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, arguments)));
    }

    private static Tool bash() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("bash", "Runs a command.", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("ran bash");
            }
        };
    }
}
