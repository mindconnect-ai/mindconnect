package ai.mindconnect.agent.session.builder;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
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
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A tool given to a session that says it changes things asks before it runs, unless a rule or the
 * choice for un-ruled tools lets it; one that only reads runs; an agent's binding can make any ask.
 */
@Timeout(30)
class ChangingToolPermissionTest {

    private final AtomicInteger ran = new AtomicInteger();
    private final Tool clock = Tool.of("clock", "Tells the time.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "noon";
    });
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "deployed";
    }));

    @Test
    void an_unruled_tool_that_only_reads_runs() throws InterruptedException {
        Turn turn = once(builder(clock), agentNaming("clock"), "clock");

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void an_unruled_tool_that_changes_things_waits_for_a_person() throws InterruptedException {
        Turn turn = once(builder(deploy), agentNaming("deploy"), "deploy");

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_rule_that_allows_a_changing_tool_lets_it_run() throws InterruptedException {
        Turn turn = once(builder(deploy).permissionRule(PermissionRule.allow("deploy")), agentNaming("deploy"),
                "deploy");

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void unruled_tools_allowed_lets_a_changing_tool_run() throws InterruptedException {
        Turn turn = once(builder(deploy).permissionMode(PermissionMode.ALLOW), agentNaming("deploy"), "deploy");

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void unruled_tools_denied_offers_no_tool() throws InterruptedException {
        CallingModel model = new CallingModel("clock");
        once(builder(clock).permissionMode(PermissionMode.DENY), agentNaming("clock"), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("clock");
        assertThat(ran).hasValue(0);
    }

    @Test
    void an_agent_binding_that_needs_approval_asks_for_a_tool_that_only_reads() throws InterruptedException {
        AgentDefinition plain = agentNaming("clock");
        AgentDefinition asking = AgentDefinition.builder()
                .name(plain.name())
                .description(plain.description())
                .instructions(plain.instructions())
                .modelSettings(plain.modelSettings())
                .toolBindings(List.of(new ToolBinding("clock", false, Map.of(ToolBinding.NEEDS_APPROVAL, true))))
                .maxRounds(plain.maxRounds())
                .metadata(plain.metadata())
                .build();
        Turn turn = once(builder(clock).permissionMode(PermissionMode.ALLOW), asking, "clock");

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_deny_beats_an_allow_for_every_tool_whatever_their_order() throws InterruptedException {
        CallingModel model = new CallingModel("clock");
        once(builder(clock).permissionRule(PermissionRule.allow(PermissionRule.ANY), PermissionRule.deny("clock")),
                agentNaming("clock"), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("clock");
        assertThat(ran).hasValue(0);
    }

    @Test
    void an_ask_beats_an_allow_that_comes_before_it() throws InterruptedException {
        Turn turn = once(builder(clock).permissionRule(PermissionRule.allow("clock"), PermissionRule.ask("clock")),
                agentNaming("clock"), "clock");

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private static SessionRuntimeBuilder builder(Tool tool) {
        return new SessionRuntimeBuilder().tool(tool);
    }

    private static AgentDefinition agentNaming(String toolName) {
        return AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions("You operate.")
                .model("any")
                .tools(List.of(toolName))
                .build();
    }

    /** One turn in which the model calls the tool; the turn as it stands once it ended or waits. */
    private static Turn once(SessionRuntimeBuilder builder, AgentDefinition agent, String toolName)
            throws InterruptedException {
        return once(builder, agent, new CallingModel(toolName));
    }

    private static Turn once(SessionRuntimeBuilder builder, AgentDefinition agent, CallingModel model)
            throws InterruptedException {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = builder.registry(registry).agent(agent).modelGateway(model).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent));
            TurnService turns = registry.get(TurnService.class);
            TurnId id = turns.submit(TurnRequest.text(session.id(), "Go."), TurnListener.NOBODY);
            long deadline = System.currentTimeMillis() + 10_000;
            while (!turns.findTurn(id).orElseThrow().status().isFinal() && !turns.findTurn(id).orElseThrow().waitsForAnswer()) {
                assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
                Thread.sleep(10);
            }
            return turns.findTurn(id).orElseThrow();
        }
    }

    /** Calls one tool in its first round, then answers; keeps what it was offered. */
    private static final class CallingModel implements ModelGateway {
        private final String toolName;
        private final AtomicInteger round = new AtomicInteger();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        CallingModel(String toolName) {
            this.toolName = toolName;
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (requestId.value().startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(prompt);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("c1", toolName, Map.of())))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
