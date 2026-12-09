package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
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
 * A rule is for the tool, not for a name: a rule naming the tool covers every alias an agent's binding
 * gives it; a rule naming an alias names no tool and covers nothing. Offer, call and approval alike.
 */
@Timeout(30)
class AliasedToolPermissionTest {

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
    void a_rule_denying_the_tool_takes_its_alias_from_the_offer_and_refuses_a_call_under_it()
            throws InterruptedException {
        CallingModel model = new CallingModel("time");
        Turn turn = once(builder(clock).permissionRule(PermissionRule.deny("clock")),
                agent(ToolBinding.of("time").forTool("clock")), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("time");
        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_rule_asking_for_the_tool_asks_for_a_call_under_its_alias() throws InterruptedException {
        Turn turn = once(builder(clock).permissionRule(PermissionRule.ask("clock")),
                agent(ToolBinding.of("time").forTool("clock")), new CallingModel("time"));

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_rule_allowing_the_tool_lets_a_call_under_its_alias_run_unasked() throws InterruptedException {
        Turn turn = once(builder(deploy).permissionRule(PermissionRule.allow("deploy")),
                agent(ToolBinding.of("ship").forTool("deploy")), new CallingModel("ship"));

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void a_rule_names_a_tool_never_an_alias() throws InterruptedException {
        CallingModel model = new CallingModel("clock");
        Turn turn = once(builder(clock).permissionRule(PermissionRule.deny("time")),
                agent(ToolBinding.of("clock"), ToolBinding.of("time").forTool("clock")), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .as("a rule naming an alias names no tool").contains("clock", "time");
        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private static SessionRuntimeBuilder builder(Tool tool) {
        return new SessionRuntimeBuilder().tool(tool).without(SessionTitleGeneratorPlugin.class);
    }

    private static AgentDefinition agent(ToolBinding... bindings) {
        return AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions("You operate.")
                .model("any")
                .toolBindings(bindings)
                .build();
    }

    /** One turn in which the model calls the tool; the turn as it stands once it ended or waits. */
    private static Turn once(SessionRuntimeBuilder builder, AgentDefinition agent, CallingModel model)
            throws InterruptedException {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = builder.registry(registry).agent(agent).modelGateway(model).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(agent));
            TurnService turns = registry.get(TurnService.class);
            TurnId id = turns.submit(TurnRequest.text(session.id(), "Go."), TurnListener.NOBODY);
            long deadline = System.currentTimeMillis() + 10_000;
            while (!turns.findTurn(id).orElseThrow().standsStill()) {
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
