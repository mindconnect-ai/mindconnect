package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.loop.domain.PermissionMode;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.user.domain.NewUserTool;

/**
 * A rule the program states about a tool of the registry holds: the registry switches its tools on
 * for whoever states nothing, it does not overrule what was stated.
 */
@Timeout(30)
class RegistryToolPermissionTest {

    /** Calls deploy once, then answers; keeps the tools each turn was offered. */
    private static final class DeployingModel implements ModelGateway {
        private final AtomicInteger round = new AtomicInteger();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
        private volatile String called = "deploy";

        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
            if (requestId.startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(request);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("d1", called, Map.of())))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(10, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "Deploys.", "You operate.")
            .withTools(List.of("deploy"));

    @TempDir
    Path data;

    private final DeployingModel model = new DeployingModel();
    private final AtomicInteger deployed = new AtomicInteger();
    private final Tool deploy = Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        deployed.incrementAndGet();
        return "deployed";
    });

    @Test
    void a_registry_tool_the_builder_says_to_ask_about_waits_for_a_person() throws InterruptedException {
        try (ManagementRuntime runtime = installation(PermissionRule.ask("deploy"))) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_the_builder_denies_is_not_offered() throws InterruptedException {
        try (ManagementRuntime runtime = installation(PermissionRule.deny("deploy"))) {
            deployOnce(runtime.sessionRuntime());

            assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("deploy");
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_the_builder_denies_is_not_offered_although_a_rule_allows_every_tool() throws InterruptedException {
        try (ManagementRuntime runtime = installation(PermissionRule.allow(PermissionRule.ANY), PermissionRule.deny("deploy"))) {
            deployOnce(runtime.sessionRuntime());

            assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("deploy");
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_the_builder_asks_about_every_time_waits_though_the_settings_file_allows_it(
            @TempDir Path home) throws IOException, InterruptedException {
        Files.writeString(home.resolve("settings.json"), "{\"permissions\": {\"allow\": [\"deploy\"]}}");
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .settingsFiles(home).tool(deploy).agent(OPERATOR)
                .permissionRule(PermissionRule.ask("deploy")).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    /** Outside a project the file's top-level allow is where "allow always" lands: it satisfies an ask. */
    @Test
    void a_registry_tool_the_builder_says_to_ask_about_runs_where_the_settings_file_allowed_it_for_good(
            @TempDir Path home) throws IOException, InterruptedException {
        Files.writeString(home.resolve("settings.json"), "{\"permissions\": {\"allow\": [\"deploy\"]}}");
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .settingsFiles(home).tool(deploy).agent(OPERATOR)
                .permissionRule(PermissionRule.ask("deploy")).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(deployed).hasValue(1);
        }
    }

    @Test
    void a_registry_tool_no_rule_names_runs() throws InterruptedException {
        try (ManagementRuntime runtime = installation()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(deployed).hasValue(1);
        }
    }

    @Test
    void a_registry_tool_the_settings_file_says_to_ask_about_waits_for_a_person_though_the_builder_allows_it(
            @TempDir Path home) throws IOException, InterruptedException {
        Files.writeString(home.resolve("settings.json"), "{\"permissions\": {\"ask\": [\"deploy\"]}}");
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .settingsFiles(home).tool(deploy).agent(OPERATOR)
                .permissionRule(PermissionRule.allow("deploy")).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_a_session_runtime_says_to_ask_about_waits_for_a_person() throws InterruptedException {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(ToolFactory.class, ToolFactory.of(deploy));
        try (SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .plugin(new ToolRegistryPlugin()).agent(OPERATOR)
                .permissionRule(PermissionRule.ask("deploy")).build()) {
            Turn turn = deployOnce(runtime);

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_that_changes_things_no_rule_names_waits_for_a_person() throws InterruptedException {
        try (ManagementRuntime runtime = installationOf(changingDeploy()).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_that_changes_things_runs_where_a_rule_allows_it() throws InterruptedException {
        try (ManagementRuntime runtime = installationOf(changingDeploy())
                .permissionRule(PermissionRule.allow("deploy")).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(deployed).hasValue(1);
        }
    }

    @Test
    void a_registry_tool_that_changes_things_runs_where_unruled_tools_are_allowed() throws InterruptedException {
        try (ManagementRuntime runtime = installationOf(changingDeploy())
                .permissionMode(PermissionMode.ALLOW).build()) {
            Turn turn = deployOnce(runtime.sessionRuntime());

            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(deployed).hasValue(1);
        }
    }

    @Test
    void a_registry_tool_the_agent_names_is_refused_where_unruled_tools_are_denied() throws InterruptedException {
        try (ManagementRuntime runtime = installationOf(deploy).permissionMode(PermissionMode.DENY).build()) {
            deployOnce(runtime.sessionRuntime());

            assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("deploy");
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_registry_tool_that_only_reads_waits_for_a_person_where_the_agents_binding_needs_approval()
            throws InterruptedException {
        AgentDefinition asking = new AgentDefinition(OPERATOR.name(), OPERATOR.description(),
                OPERATOR.instructions(), OPERATOR.modelSettings(),
                List.of(new ToolBinding("deploy", false, Map.of(ToolBinding.NEEDS_APPROVAL, true))),
                OPERATOR.maxRounds(), OPERATOR.metadata());
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(deploy).agent(asking).permissionMode(PermissionMode.ALLOW).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(ADA, asking));
            Turn turn = deployOnce(runtime.sessionRuntime(), session);

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_users_own_alias_of_a_tool_a_rule_denies_is_neither_offered_nor_run() throws InterruptedException {
        model.called = "ship";
        try (ManagementRuntime runtime = installation(PermissionRule.deny("deploy"))) {
            runtime.userToolService().add(ADA, NewUserTool.builder("deploy").alias("ship").build());
            deployOnce(runtime.sessionRuntime());

            assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name)
                    .doesNotContain("deploy", "ship");
            assertThat(deployed).hasValue(0);
        }
    }

    @Test
    void a_binding_that_needs_approval_does_not_offer_a_tool_where_unruled_tools_are_denied()
            throws InterruptedException {
        AgentDefinition asking = OPERATOR.withToolBindings(ToolBinding.of("deploy").withNeedsApproval(true));
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(deploy).agent(asking).permissionMode(PermissionMode.DENY).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(ADA, asking));
            Turn turn = deployOnce(runtime.sessionRuntime(), session);

            assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("deploy");
            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(deployed).hasValue(0);
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private Tool changingDeploy() {
        return Tool.needingApproval(deploy);
    }

    private ManagementRuntimeBuilder installationOf(Tool tool) {
        return new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(tool).agent(OPERATOR);
    }

    private ManagementRuntime installation(PermissionRule... rule) {
        return new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(deploy).agent(OPERATOR).permissionRule(rule).build();
    }

    /** One turn in which the model calls deploy; the turn as it stands once it ended or waits. */
    private static Turn deployOnce(SessionRuntime runtime) throws InterruptedException {
        return deployOnce(runtime, runtime.sessionService().open(SessionSpec.of(ADA, OPERATOR)));
    }

    private static Turn deployOnce(SessionRuntime runtime, Session session) throws InterruptedException {
        TurnService turns = runtime.turnService();
        TurnId id = turns.submit(TurnRequest.text(session.id(), "Deploy."));
        long deadline = System.currentTimeMillis() + 10_000;
        while (!turns.find(id).orElseThrow().status().isFinal() && !turns.find(id).orElseThrow().waitsForAnswer()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
        return turns.find(id).orElseThrow();
    }
}
