package ai.mindconnect.agent.starter.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.management.attachment.IngestionWorkflow;
import ai.mindconnect.agent.management.workflow.IngestionWorkflowPlugin;
import ai.mindconnect.agent.management.workflow.ProjectWorkflowPlugin;
import ai.mindconnect.agent.management.workflow.RuntimeToolInvoker;
import ai.mindconnect.agent.management.workflow.WorkflowStepInvokerPlugin;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.agent.tools.workflow.step.AgentInvokers;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * With this starter the runtime the session starter builds runs a project's workflows, a store's ingestion
 * workflow and the steps that call its agents and tools; without a runtime nothing of it is wired.
 */
class WorkflowPluginsTest {

    @TempDir
    Path dataDirectory;

    @BeforeEach
    @AfterEach
    void noInvokers() {
        AgentInvokers.clear();
        ToolInvokers.clear();
    }

    @Test
    void the_runtime_finds_the_workflow_plugins_and_the_steps_call_it() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class,
                        NamespacedWorkflowStoresAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.migrations.enabled=false",
                        "mindconnect.workflow.agent-call-timeout=5m")
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                    }
                })
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.plugin(ProjectWorkflowPlugin.class)).isNotNull();
                    assertThat(registry.plugin(IngestionWorkflowPlugin.class)).isNotNull();
                    assertThat(registry.plugin(WorkflowStepInvokerPlugin.class)).isNotNull();
                    assertThat(registry.find(IngestionWorkflow.class)).isPresent();
                    assertThat(ToolInvokers.getOrNull()).isInstanceOf(RuntimeToolInvoker.class);
                });
    }

    @Test
    void without_the_runtime_the_steps_are_left_alone() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(NamespacedWorkflowStoresAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(ToolInvokers.getOrNull()).isNull();
                });
    }
}
