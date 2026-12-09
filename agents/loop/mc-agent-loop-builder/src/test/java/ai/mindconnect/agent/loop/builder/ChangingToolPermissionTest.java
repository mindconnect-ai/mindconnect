package ai.mindconnect.agent.loop.builder;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.schema.Schema;

/**
 * A tool that changes things asks before it runs in a bare loop, unless a rule or the choice for
 * un-ruled tools lets it run; one that only reads runs. Where nobody answers, the turn stops waiting
 * and the caller answers through {@code resume}.
 */
class ChangingToolPermissionTest {

    private final AtomicInteger ran = new AtomicInteger();
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "deployed";
    }));
    private final Tool clock = Tool.of("clock", "Tells the time.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "noon";
    });

    @Test
    void an_unruled_tool_that_only_reads_runs() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(clock), "clock");

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(1);
    }

    @Test
    void an_unruled_tool_that_changes_things_asks_and_runs_once_approved() {
        AgentLoopBuilder builder = new AgentLoopBuilder().tool(deploy);
        var loop = builder.modelGateway(new CallingModel("deploy")).instructions("Go.").build();
        TurnContext turn = TurnContext.of(new InMemoryTurnJournal());

        TurnOutcome waiting = loop.run(turn, TurnMessage.user("Go."));

        assertThat(waiting.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
        TurnOutcome done = loop.resume(turn, InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));
        assertThat(done.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(1);
    }

    @Test
    void a_rule_that_allows_a_changing_tool_lets_it_run() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(deploy).permissionRule(PermissionRule.allow("deploy")),
                "deploy");

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(1);
    }

    @Test
    void unruled_tools_allowed_lets_a_changing_tool_run() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(deploy).permissionMode(PermissionMode.ALLOW), "deploy");

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(1);
    }

    @Test
    void an_agent_binding_that_needs_approval_asks_for_a_tool_that_only_reads() {
        AgentDefinition plain = AgentDefinition.builder()
                .name("a")
                .description("A.")
                .instructions("Go.")
                .model("any")
                .build();
        AgentDefinition agent = AgentDefinition.builder()
                .name(plain.name())
                .description(plain.description())
                .instructions(plain.instructions())
                .modelSettings(plain.modelSettings())
                .toolBindings(List.of(new ToolBinding("clock", false, Map.of(ToolBinding.NEEDS_APPROVAL, true))))
                .maxRounds(plain.maxRounds())
                .metadata(plain.metadata())
                .build();
        var loop = new AgentLoopBuilder().tool(clock).permissionMode(PermissionMode.ALLOW)
                .modelGateway(new CallingModel("clock")).turnAgent(agent).build();

        TurnOutcome outcome = loop.run(TurnContext.of(new InMemoryTurnJournal()), TurnMessage.user("Go."));

        assertThat(outcome.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_deny_beats_an_allow_for_every_tool_whatever_their_order() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(deploy)
                .permissionRule(PermissionRule.allow(PermissionRule.ANY), PermissionRule.deny("deploy")), "deploy");

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(0);
    }

    @Test
    void unruled_tools_denied_leaves_a_tool_a_rule_allows_running() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(deploy).permissionMode(PermissionMode.DENY)
                .permissionRule(PermissionRule.allow("deploy")), "deploy");

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(ran).hasValue(1);
    }

    private static TurnOutcome once(AgentLoopBuilder builder, String toolName) {
        return builder.modelGateway(new CallingModel(toolName)).instructions("Go.").build()
                .run(TurnContext.of(new InMemoryTurnJournal()), TurnMessage.user("Go."));
    }

    /** Calls one tool in its first round, then answers. */
    private static final class CallingModel implements ModelGateway {
        private final String toolName;
        private final AtomicInteger round = new AtomicInteger();

        CallingModel(String toolName) {
            this.toolName = toolName;
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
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
