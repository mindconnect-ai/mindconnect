package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.schema.Schema;

/**
 * A rule is for the tool, not for a name, in a loop as in a session: a rule naming the tool covers
 * every alias an agent's binding gives it; a rule naming an alias names no tool and covers nothing.
 */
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
    void a_rule_denying_the_tool_takes_its_alias_from_the_offer_and_refuses_a_call_under_it() {
        CallingModel model = new CallingModel("time");
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(clock).permissionRule(PermissionRule.deny("clock")),
                agent(ToolBinding.of("time").forTool("clock")), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("time");
        assertThat(outcome.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_rule_denying_the_skill_tool_takes_its_alias_from_the_offer() {
        CallingModel model = new CallingModel("read_howto");
        once(new AgentLoopBuilder().tool(clock).permissionRule(PermissionRule.deny(SkillToolResolver.TOOL)),
                agent(ToolBinding.of("clock"), ToolBinding.of("read_howto").forTool(SkillToolResolver.TOOL)), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("read_howto");
    }

    @Test
    void a_rule_asking_for_the_tool_asks_for_a_call_under_its_alias() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(clock).permissionRule(PermissionRule.ask("clock")),
                agent(ToolBinding.of("time").forTool("clock")), new CallingModel("time"));

        assertThat(outcome.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void a_rule_allowing_the_tool_lets_a_call_under_its_alias_run_unasked() {
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(deploy).permissionRule(PermissionRule.allow("deploy")),
                agent(ToolBinding.of("ship").forTool("deploy")), new CallingModel("ship"));

        assertThat(outcome.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void a_rule_names_a_tool_never_an_alias() {
        CallingModel model = new CallingModel("clock");
        TurnOutcome outcome = once(new AgentLoopBuilder().tool(clock).permissionRule(PermissionRule.deny("time")),
                agent(ToolBinding.of("clock"), ToolBinding.of("time").forTool("clock")), model);

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name)
                .as("a rule naming an alias names no tool").contains("clock", "time");
        assertThat(outcome.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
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

    private static TurnOutcome once(AgentLoopBuilder builder, AgentDefinition agent, CallingModel model) {
        return builder.modelGateway(model).turnAgent(agent).build()
                .run(TurnContext.of(new InMemoryTurnJournal()), TurnMessage.user("Go."));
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
