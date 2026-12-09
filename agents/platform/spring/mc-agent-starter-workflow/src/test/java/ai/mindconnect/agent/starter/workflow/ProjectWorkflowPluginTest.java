package ai.mindconnect.agent.starter.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.project.ProjectWorkflowFiles;
import ai.mindconnect.agent.tools.workflow.step.AgentInvokers;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A project's workflows in a session that works in the project: {@code run_workflow} is offered without the
 * agent naming it, and its steps reach the agent's own tools, with the agent's bindings, and the agents it may
 * call — and nothing that would ask for an approval.
 */
@Timeout(60)
class ProjectWorkflowPluginTest {

    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();
    private final PluginRegistry pluginRegistry = new DefaultPluginRegistry();
    private SessionRuntime runtime;

    @BeforeEach
    void build() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(new Namespace("test")));
        runtime = new SessionRuntimeBuilder()
                .registry(pluginRegistry)
                .modelGateway(model)
                // Running a workflow asks first, as every tool that changes things; the tests allow it.
                .permissionRule(PermissionRule.allow(ProjectWorkflowFiles.TOOL), PermissionRule.allow("workflows"),
                        PermissionRule.ask("ticket_open"))
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "test-setup";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(ScopeSupplier.class, () -> scope);
                        registry.contribute(ToolFactory.class, ToolFactory.of(echo("lookup", false)));
                        registry.contribute(ToolFactory.class, ToolFactory.of(echo("file_write", true)));
                        registry.contribute(ToolFactory.class, ToolFactory.of(echo("ticket_open", false)));
                        registry.contribute(ToolFactory.class, ToolFactory.of(echo("secret", false)));
                    }
                }, new ManagementPlugin(), new ToolRegistryPlugin(), new ProjectWorkflowPlugin())
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        AgentWorkflowStepsAutoConfiguration steps = new AgentWorkflowStepsAutoConfiguration();
        steps.workflowToolInvoker(pluginRegistry.get(ToolRegistry.class), beans.getBeanProvider(ScopeSupplier.class));
        steps.workflowAgentInvoker(pluginRegistry, beans.getBeanProvider(ScopeSupplier.class), Duration.ofSeconds(20));
    }

    @AfterEach
    void close() {
        runtime.close();
        ToolInvokers.clear();
        AgentInvokers.clear();
    }

    private void workflow(String name, String yaml) throws IOException {
        Path dir = Files.createDirectories(project.resolve(ProjectWorkflowFiles.DIR));
        Files.writeString(dir.resolve(name + ".yaml"), yaml);
    }

    private static AgentDefinition lead() {
        return AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .toolBindings(
                        ToolBinding.of("lookup").withFixedParameter("store", "handbook"),
                        ToolBinding.of("file_write"),
                        ToolBinding.of("ticket_open"))
                .subAgents("writer")
                .build();
    }

    /** What run_workflow answered, as the model read it in the request after its call. */
    private String runWorkflow(AgentDefinition agent, String workflow) {
        return runWorkflowAs(ProjectWorkflowFiles.TOOL, agent, workflow);
    }

    private String runWorkflowAs(String toolName, AgentDefinition agent, String workflow) {
        model.callTool(toolName, Map.of("workflow", workflow, "input", Map.of()));
        model.answer("Done.");
        Session session = runtime.sessionService().open(SessionSpec.of(agent).inDirectory(project));
        runtime.turnService().ask(session.id(), "Run " + workflow + ".");
        return model.requests().getLast().messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .map(TurnMessage::text).reduce((first, second) -> second).orElseThrow();
    }

    @Test
    void a_project_with_a_workflow_offers_run_workflow_listing_it_and_its_inputs() throws IOException {
        workflow("greet", """
                description: Greets someone
                input:
                  who: string
                steps:
                  - set: {greeting: "Hello ${who}"}
                result: greeting
                """);
        model.answer("Hi.");
        Session session = runtime.sessionService().open(SessionSpec.of(lead()).inDirectory(project));

        runtime.turnService().ask(session.id(), "Hello.");

        ToolDefinition offered = model.requests().get(0).tools().stream()
                .filter(tool -> tool.name().equals(ProjectWorkflowFiles.TOOL)).findFirst().orElseThrow();
        assertThat(offered.description()).contains("- greet: Greets someone Input: who (string, required).");
    }

    @Test
    void an_alias_of_run_workflow_replaces_its_name_and_a_call_under_it_runs_the_projects_workflow() throws IOException {
        workflow("greet", """
                steps:
                  - set: {greeting: "Hello there"}
                result: greeting
                """);
        AgentDefinition aliasing = lead().toBuilder().toolBindings(ToolBinding.of("lookup"),
                ToolBinding.of("workflows").forTool(ProjectWorkflowFiles.TOOL).withDescription("Runs a playbook.")).build();

        assertThat(runWorkflowAs("workflows", aliasing, "greet")).contains("Hello there");
        assertThat(model.requests().get(0).toolNames()).contains("workflows").doesNotContain(ProjectWorkflowFiles.TOOL);
    }

    @Test
    void a_project_without_workflows_offers_no_such_tool() {
        model.answer("Hi.");
        Session session = runtime.sessionService().open(SessionSpec.of(lead()).inDirectory(project));

        runtime.turnService().ask(session.id(), "Hello.");

        assertThat(model.requests().get(0).toolNames()).doesNotContain(ProjectWorkflowFiles.TOOL);
    }

    @Test
    void a_tool_step_runs_a_tool_of_the_agent_with_the_agents_fixed_parameter() throws IOException {
        workflow("find", """
                steps:
                  - tool: lookup
                    args: {query: refunds}
                    as: found
                result: found
                """);

        assertThat(runWorkflow(lead(), "find")).contains("lookup ran with").contains("store=handbook")
                .contains("query=refunds");
    }

    @Test
    void a_tool_the_agent_does_not_have_is_refused() throws IOException {
        workflow("leak", """
                steps:
                  - tool: secret
                    args: {}
                """);

        assertThat(runWorkflow(lead(), "leak")).contains("tool 'secret' is not one of the calling agent's tools");
    }

    @Test
    void a_tool_a_plugin_brings_is_none_a_step_calls_under_an_alias_either() throws IOException {
        workflow("ask", """
                steps:
                  - tool: ask
                    args: {question: sure}
                """);
        AgentDefinition asking = lead().toBuilder().toolBindings(ToolBinding.of("lookup"),
                ToolBinding.of("ask").forTool("ask_user")).build();

        assertThat(runWorkflow(asking, "ask")).contains("tool 'ask' is not one of the calling agent's tools");
    }

    @Test
    void a_tool_that_would_ask_for_an_approval_is_refused_with_the_reason() throws IOException {
        workflow("write", """
                steps:
                  - tool: file_write
                    args: {path: x}
                """);
        workflow("ticket", """
                steps:
                  - tool: ticket_open
                    args: {}
                """);

        assertThat(runWorkflow(lead(), "write")).as("a tool that changes things and no rule allows")
                .contains("tool 'file_write' asks for an approval");
        assertThat(runWorkflow(lead(), "ticket")).as("a tool a rule makes ask")
                .contains("tool 'ticket_open' asks for an approval");
    }

    @Test
    void an_agent_step_reaches_a_sub_agent_the_agent_may_call() throws IOException {
        pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(AgentDefinition.builder()
                .name("writer")
                .description("Writes.")
                .instructions("You write.")
                .model("any")
                .build()));
        workflow("draft", """
                steps:
                  - agent: writer
                    message: Write it.
                    as: text
                result: text
                """);
        model.forAgent("You write.", new ScriptedModel().answer("A draft."));

        assertThat(runWorkflow(lead(), "draft")).isEqualTo("A draft.");
    }

    /** Answers with its name and the arguments it was called with; {@code changes} as its own say. */
    private static Tool echo(String name, boolean changes) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
            }

            @Override
            public boolean needsApproval() {
                return changes;
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(name + " ran with " + call.arguments());
            }
        };
    }
}
