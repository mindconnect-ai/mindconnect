package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.schema.Schema;

/**
 * One table of binding, setting for unruled tools and rule, and a bare loop, a session and an
 * installation each give the result the table says: the one decision, made in one place.
 */
@Timeout(60)
class ToolPermissionTableTest {

    private enum Result { RUN, WAIT, DENY }

    private static final UserId ADA = UserId.of("ada");

    @TempDir
    Path data;

    private final AtomicInteger ran = new AtomicInteger();
    private final Tool deploy = Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "deployed";
    });

    @ParameterizedTest(name = "binding asks {0}, unruled {1}, rule {2}: {3}")
    @CsvSource({
            "false, , , RUN",
            "false, , ALLOW, RUN",
            "false, , ASK, WAIT",
            "false, , DENY, DENY",
            "false, ALLOW, , RUN",
            "false, ALLOW, ASK, WAIT",
            "false, ALLOW, DENY, DENY",
            "false, ASK, , WAIT",
            "false, ASK, ALLOW, RUN",
            "false, ASK, DENY, DENY",
            "false, DENY, , DENY",
            "false, DENY, ALLOW, RUN",
            "false, DENY, ASK, WAIT",
            "true, , , WAIT",
            "true, , ALLOW, WAIT",
            "true, , DENY, DENY",
            "true, ALLOW, , WAIT",
            "true, ASK, ALLOW, WAIT",
            "true, DENY, , DENY",
            "true, DENY, ALLOW, WAIT",
            "true, DENY, DENY, DENY",
    })
    void a_loop_a_session_and_an_installation_decide_alike(boolean bindingAsks, PermissionEffect unruled,
                                                           PermissionEffect rule, Result expected)
            throws InterruptedException {
        AgentDefinition agent = AgentDefinition.of("operator", "Operates.", "You operate.")
                .withToolBindings(ToolBinding.of("deploy").withNeedsApproval(bindingAsks));
        PermissionRule[] rules = rule == null ? new PermissionRule[0]
                : new PermissionRule[] {new PermissionRule("deploy", rule)};

        assertThat(inLoop(agent, Optional.ofNullable(unruled), rules)).as("loop").isEqualTo(expected);
        assertThat(inSession(agent, Optional.ofNullable(unruled), rules)).as("session").isEqualTo(expected);
        assertThat(inInstallation(agent, Optional.ofNullable(unruled), rules)).as("installation").isEqualTo(expected);
    }

    private Result inLoop(AgentDefinition agent, Optional<PermissionEffect> unruled, PermissionRule[] rules) {
        ran.set(0);
        DeployingModel model = new DeployingModel();
        AgentLoopBuilder builder = new AgentLoopBuilder().modelGateway(model).tool(deploy).turnAgent(agent)
                .permissionRule(rules);
        unruled.ifPresent(builder::unruledTools);
        TurnOutcome outcome = builder.build().start(TurnContext.of(new InMemoryTurnJournal()), TurnMessage.user("Go."));
        return resultOf(model, outcome.waitsForAnswer());
    }

    private Result inSession(AgentDefinition agent, Optional<PermissionEffect> unruled, PermissionRule[] rules)
            throws InterruptedException {
        ran.set(0);
        DeployingModel model = new DeployingModel();
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().modelGateway(model).tool(deploy).agent(agent)
                .permissionRule(rules).without(SessionTitleGeneratorPlugin.class);
        unruled.ifPresent(builder::unruledTools);
        try (SessionRuntime runtime = builder.build()) {
            return resultOf(model, once(runtime, agent).waitsForAnswer());
        }
    }

    private Result inInstallation(AgentDefinition agent, Optional<PermissionEffect> unruled, PermissionRule[] rules)
            throws InterruptedException {
        ran.set(0);
        DeployingModel model = new DeployingModel();
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().modelGateway(model)
                .dataDirectory(data.resolve("installation-" + System.nanoTime())).tool(deploy).agent(agent)
                .permissionRule(rules);
        unruled.ifPresent(builder::unruledTools);
        try (ManagementRuntime runtime = builder.build()) {
            return resultOf(model, once(runtime.sessionRuntime(), agent).waitsForAnswer());
        }
    }

    private Result resultOf(DeployingModel model, boolean waits) {
        boolean offered = model.prompts.getFirst().tools().stream().map(ToolDefinition::name).anyMatch("deploy"::equals);
        if (!offered) {
            assertThat(ran).as("a tool not offered does not run").hasValue(0);
            return Result.DENY;
        }
        if (waits) {
            assertThat(ran).as("a call that waits has not run").hasValue(0);
            return Result.WAIT;
        }
        assertThat(ran).hasValue(1);
        return Result.RUN;
    }

    private static Turn once(SessionRuntime runtime, AgentDefinition agent) throws InterruptedException {
        TurnService turns = runtime.turnService();
        TurnId id = turns.submit(TurnRequest.text(runtime.sessionService().open(SessionSpec.of(ADA, agent)).id(), "Go."));
        long deadline = System.currentTimeMillis() + 10_000;
        while (!turns.find(id).orElseThrow().standsStill()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
        return turns.find(id).orElseThrow();
    }

    /** Calls deploy in its first round, then answers; keeps what each round was offered. */
    private static final class DeployingModel implements ModelGateway {
        private final AtomicInteger round = new AtomicInteger();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            if (requestId.startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(prompt);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(new ToolCall("c1", "deploy", Map.of())))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    }
}
