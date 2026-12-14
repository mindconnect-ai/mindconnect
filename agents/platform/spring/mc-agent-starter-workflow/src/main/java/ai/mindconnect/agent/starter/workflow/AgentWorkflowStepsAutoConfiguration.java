package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.management.workflow.IngestionWorkflowPlugin;
import ai.mindconnect.agent.management.workflow.ProjectWorkflowPlugin;
import ai.mindconnect.agent.management.workflow.RuntimeAgentInvoker;
import ai.mindconnect.agent.management.workflow.RuntimeToolInvoker;
import ai.mindconnect.agent.management.workflow.WorkflowCaller;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.step.AgentInvoker;
import ai.mindconnect.agent.tools.workflow.step.AgentInvokers;
import ai.mindconnect.agent.tools.workflow.step.ToolInvoker;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Publishes the {@link AgentInvoker} and {@link ToolInvoker} the workflow steps call,
 * the {@link ProjectWorkflowPlugin} and the {@link IngestionWorkflowPlugin}. Steps are made by ServiceLoader without
 * Spring access, so the invokers go through the static {@link AgentInvokers} and
 * {@link ToolInvokers} holders.
 */
@AutoConfiguration
@ConditionalOnBean(ToolRegistry.class)
public class AgentWorkflowStepsAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkflowStepsAutoConfiguration.class);

    /**
     * @param timeout how long an agent-call step waits for the agent's answer
     *                ({@code mindconnect.workflow.agent-call-timeout}, ISO-8601, default ten minutes)
     */
    @Bean
    @ConditionalOnBean(PluginRegistry.class)
    AgentInvoker workflowAgentInvoker(PluginRegistry pluginRegistry, ObjectProvider<ScopeSupplier> scope,
                                      @org.springframework.beans.factory.annotation.Value(
                                              "${mindconnect.workflow.agent-call-timeout:PT10M}")
                                      java.time.Duration timeout) {
        AgentInvoker invoker = new RuntimeAgentInvoker(pluginRegistry, new WorkflowCaller(scope.getIfAvailable()), timeout);
        AgentInvokers.set(invoker);
        log.info("Agent-call workflow step wired to the in-process agent runtime");
        return invoker;
    }

    /** {@code run_workflow} for a session whose project keeps workflows, with the caller's tools and agents. */
    @Bean
    static Plugin projectWorkflowPlugin() {
        return new ProjectWorkflowPlugin();
    }

    /** A store's ingestion workflow, run on the engine for each file taken in. */
    @Bean
    static Plugin ingestionWorkflowPlugin() {
        return new IngestionWorkflowPlugin();
    }

    @Bean
    ToolInvoker workflowToolInvoker(ToolRegistry toolRegistry, ObjectProvider<ScopeSupplier> scope) {
        ToolInvoker invoker = new RuntimeToolInvoker(toolRegistry, new WorkflowCaller(scope.getIfAvailable()));
        ToolInvokers.set(invoker);
        log.info("Tool-call workflow step wired to the runtime's tool registry");
        return invoker;
    }
}
