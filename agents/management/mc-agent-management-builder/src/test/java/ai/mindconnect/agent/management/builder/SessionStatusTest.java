package ai.mindconnect.agent.management.builder;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The status a list of sessions shows is the one kept by the session lifecycle as the real turns
 * of an installation begin, ask, are answered and end: no fake turn service decides the order of
 * those events here.
 */
@Timeout(30)
class SessionStatusTest {

    /** Each agent answers from a script of its own; the background calls for a title get a title. */
    private static final class ScriptedModel implements ModelGateway {
        private final Map<String, Deque<TurnMessage>> scripts = new ConcurrentHashMap<>();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        void add(String instructions, TurnMessage answer) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).add(answer);
        }

        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request,
                                          TurnEventListener events, BooleanSupplier cancelRequested) {
            if (requestId.value().startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(request);
            Deque<TurnMessage> script = scripts.entrySet().stream()
                    .filter(entry -> request.instructions().startsWith(entry.getKey()))
                    .map(Map.Entry::getValue).findFirst().orElse(new ArrayDeque<>());
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()),
                    Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final String LEADS = "You delegate.";
    private static final String OPERATES = "You operate.";
    private static final AgentDefinition OPERATOR = askingToDeploy(AgentDefinition.builder()
            .name("operator")
            .description("Deploys.")
            .instructions(OPERATES)
            .model("any")
            .build());
    private static final AgentDefinition LEAD = askingToDeploy(AgentDefinition.builder()
            .name("lead")
            .description("Delegates.")
            .instructions(LEADS)
            .model("any")
            .tools(List.of("hold"))
            .subAgents(List.of("operator"))
            .build());

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel();
    private final CountDownLatch held = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final Tool hold = Tool.of("hold", "Waits until the test lets it go.", Schema.object(), arguments -> {
        held.countDown();
        try {
            release.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "let go";
    });
    private final Tool deploy = Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed");
    private ManagementRuntime runtime;
    private TurnService turns;
    private Session lead;

    private void assemble() {
        PluginRegistry registry = new DefaultPluginRegistry();
        runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .tool(hold, deploy).agent(LEAD).agent(OPERATOR).build();
        turns = registry.get(TurnService.class);
        lead = runtime.sessionRuntime().sessionService().open(SessionSpec.of(ADA, LEAD));
    }

    @AfterEach
    void close() {
        release.countDown();
        if (runtime != null) {
            runtime.close();
        }
    }

    @Test
    void a_turn_is_listed_busy_while_it_runs_and_idle_once_it_ended() throws InterruptedException {
        assemble();
        model.add(LEADS, call("h1", "hold"));
        model.add(LEADS, TurnMessage.assistant("Held."));

        TurnId turn = turns.submit(TurnRequest.text(lead.id(), "Hold on."), TurnListener.NOBODY);
        assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
        await(() -> listed() == SessionStatus.BUSY);

        release.countDown();
        await(() -> turns.findTurn(turn).orElseThrow().status().isFinal());
        await(() -> listed() == SessionStatus.IDLE);
    }

    @Test
    void a_turn_whose_tool_waits_for_approval_is_listed_so_and_idle_once_approved_and_ended()
            throws InterruptedException {
        assemble();
        model.add(LEADS, call("d1", "deploy"));
        model.add(LEADS, TurnMessage.assistant("Deployed."));

        TurnId turn = turns.submit(TurnRequest.text(lead.id(), "Deploy."), TurnListener.NOBODY);
        await(() -> listed() == SessionStatus.NEEDS_APPROVAL);

        Interruption open = turns.getOpenInterruptions(lead.id()).getFirst();
        turns.submitResume(open.turnId(), List.of(InterruptionAnswer.approve(open.id())));
        await(() -> turns.findTurn(turn).orElseThrow().status().isFinal());
        await(() -> listed() == SessionStatus.IDLE);
        assertThat(turns.findTurn(turn).orElseThrow().outcome().orElseThrow().text()).isEqualTo("Deployed.");
    }

    @Test
    void a_background_sub_agents_approval_is_listed_on_the_lead_after_its_turn_ended() throws InterruptedException {
        assemble();
        model.add(LEADS, TurnMessage.toolCalls(List.of(ToolCall.of("r1", "run_agent",
                Map.of("name", "operator", "message", "Deploy it.", "background", true)))));
        model.add(LEADS, TurnMessage.assistant("Started it."));
        model.add(OPERATES, call("d1", "deploy"));
        model.add(OPERATES, TurnMessage.assistant("Deployed it."));

        TurnId leadTurn = turns.submit(TurnRequest.text(lead.id(), "Have it deployed."), TurnListener.NOBODY);
        await(() -> turns.findTurn(leadTurn).orElseThrow().status().isFinal());
        await(() -> listed() == SessionStatus.NEEDS_APPROVAL);

        Interruption open = turns.getOpenInterruptions(lead.id()).getFirst();
        assertThat(open.sessionId()).isNotEqualTo(lead.id().value());
        turns.submitResume(open.turnId(), List.of(InterruptionAnswer.approve(open.id())));

        // The report reaches the lead as a turn of its own; once that one ended, nothing goes on in the tree.
        await(() -> model.prompts.stream().anyMatch(prompt -> prompt.instructions().startsWith(LEADS)
                && prompt.history().getLast().text().endsWith("Deployed it.")));
        await(() -> turns.findUnfinishedTurn(lead.id()).isEmpty() && turns.getOpenInterruptions(lead.id()).isEmpty());
        await(() -> listed() == SessionStatus.IDLE);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    /** The status the list shows for the lead: the one kept, not found anew. */
    private SessionStatus listed() {
        return runtime.sessionManagement().getSessions(ADA).stream()
                .filter(session -> session.id().equals(lead.id()))
                .map(ManagedSession::status).findFirst().orElseThrow();
    }

    /** The agent with the tool deploy, which its binding says to ask about before every call. */
    private static AgentDefinition askingToDeploy(AgentDefinition agent) {
        List<ToolBinding> tools = new ArrayList<>(agent.tools());
        tools.add(new ToolBinding("deploy", false, Map.of(ToolBinding.NEEDS_APPROVAL, true)));
        return AgentDefinition.builder()
                .name(agent.name())
                .description(agent.description())
                .instructions(agent.instructions())
                .modelSettings(agent.modelSettings())
                .toolBindings(tools)
                .maxRounds(agent.maxRounds())
                .metadata(agent.metadata())
                .build();
    }

    private static TurnMessage call(String callId, String toolName) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, toolName, Map.of())));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
