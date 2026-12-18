package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.tools.workflow.step.AgentCallData;
import ai.mindconnect.workflow.admin.ui.AdminStepPlugin;
import org.junit.jupiter.api.Test;

import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;

/** A host with the workflow admin beside this starter finds the agent- and tool-call steps without wiring them. */
class WorkflowAgentCallStepPluginTest {

    @Test
    void the_workflow_admin_finds_the_plugin_on_the_class_path() {
        assertThat(ServiceLoader.load(AdminStepPlugin.class).stream().map(ServiceLoader.Provider::type))
                .contains(WorkflowAgentCallStepPlugin.class);
        assertThat(new WorkflowAgentCallStepPlugin().create("agentcall")).isInstanceOf(AgentCallData.class);
    }
}
