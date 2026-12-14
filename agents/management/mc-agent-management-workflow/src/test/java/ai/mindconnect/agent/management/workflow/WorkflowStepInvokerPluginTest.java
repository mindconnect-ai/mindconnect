package ai.mindconnect.agent.management.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.step.AgentInvokers;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** The steps reach the runtime only where it has a tool registry, as the workflow starter wired them only beside one. */
class WorkflowStepInvokerPluginTest {

    @BeforeEach
    @AfterEach
    void noInvokers() {
        AgentInvokers.clear();
        ToolInvokers.clear();
    }

    @Test
    void with_a_tool_registry_the_steps_call_the_runtime() {
        PluginRegistry registry = new DefaultPluginRegistry();
        // Made when a step first calls a tool, not at start: the tools bind once the host is up.
        registry.provide(ToolRegistry.class, () -> {
            throw new AssertionError("the tool registry is made at start");
        });
        registry.install(new WorkflowStepInvokerPlugin());
        registry.start();

        assertThat(ToolInvokers.getOrNull()).isInstanceOf(RuntimeToolInvoker.class);
    }

    @Test
    void without_a_tool_registry_the_steps_are_left_alone() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new WorkflowStepInvokerPlugin());
        registry.start();

        assertThat(ToolInvokers.getOrNull()).isNull();
    }
}
