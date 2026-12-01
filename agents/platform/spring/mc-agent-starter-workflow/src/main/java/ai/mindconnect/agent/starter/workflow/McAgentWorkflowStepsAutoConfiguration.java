package ai.mindconnect.agent.starter.workflow;

import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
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
 * Publishes the {@link AgentInvoker} that lets agent-call workflow steps run a
 * full chat turn in-process, the {@link ToolInvoker} tool-call steps use, and
 * the plugin that offers a project's workflows ({@link ProjectWorkflowPlugin}).
 * Steps are instantiated by the ServiceLoader-driven workflow context factory
 * (no Spring access), so the invokers are handed over through the static
 * {@link AgentInvokers} and {@link ToolInvokers} holders.
 */
@AutoConfiguration
@ConditionalOnBean(ToolRegistry.class)
public class McAgentWorkflowStepsAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(McAgentWorkflowStepsAutoConfiguration.class);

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

    @Bean
    ToolInvoker workflowToolInvoker(ToolRegistry toolRegistry, ObjectProvider<ScopeSupplier> scope) {
        WorkflowCaller workflowCaller = new WorkflowCaller(scope.getIfAvailable());
        ToolInvoker invoker = new ToolInvoker() {
            @Override
            public String call(String toolName, java.util.Map<String, Object> arguments) {
                return call(toolName, arguments, null);
            }

            @Override
            public String call(String toolName, java.util.Map<String, Object> arguments,
                               ToolCallScope scope) {
                return call(ToolBinding.of(toolName), arguments, scope);
            }

            @Override
            public String call(ToolBinding binding, java.util.Map<String, Object> arguments,
                               ToolCallScope scope) {
                String toolName = binding.name();
                // The scope the run was started with; else the request's user;
                // else the workflow user, who owns no chat.
                ToolCallScope caller = workflowCaller.of(scope)
                        .orElseGet(() -> ToolCallScope.detached(UserId.of(WorkflowAgentCalls.WORKFLOW_USER)));
                Tool tool = toolRegistry
                        .resolve(binding, Optional.of(caller))
                        .orElseThrow(() -> new IllegalArgumentException(
                                "No tool named '" + toolName + "' is resolvable"
                                + " (known: " + toolRegistry.knownToolNames() + ")"));
                return text(toolName, tool.execute(new ToolCall("workflow", toolName, arguments)));
            }

            @Override
            public java.util.Set<String> knownToolNames() {
                return toolRegistry.knownToolNames();
            }
        };
        ToolInvokers.set(invoker);
        log.info("Tool-call workflow step wired to the runtime's tool registry");
        return invoker;
    }

    /**
     * A step reads text. A tool that stops to ask or hands the call to agents
     * cannot be answered inside a step, so the step fails with the reason.
     */
    private static String text(String toolName, ToolOutput output) {
        return switch (output) {
            case ToolOutput.Completed completed -> completed.text();
            case ToolOutput.Interrupted interrupted -> throw new IllegalStateException("Tool '" + toolName
                    + "' stopped to ask (" + interrupted.kind() + "), which a workflow step cannot answer");
            case ToolOutput.Delegated delegated -> throw new IllegalStateException("Tool '" + toolName
                    + "' handed the call to agents, which a workflow step cannot run");
        };
    }
}
