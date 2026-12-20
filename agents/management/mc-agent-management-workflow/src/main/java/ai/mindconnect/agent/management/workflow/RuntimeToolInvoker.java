package ai.mindconnect.agent.management.workflow;

import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.agent.tools.workflow.step.ToolInvoker;

/**
 * Lets the tool-call and code steps of a workflow run a tool of the runtime's
 * registry in this process, on behalf of the caller the run was started for.
 */
public final class RuntimeToolInvoker implements ToolInvoker {

    private final Supplier<ToolRegistry> toolRegistry;
    private final WorkflowCaller workflowCaller;

    /** @param toolRegistry asked per call: the registry is made once the host is up, after this invoker */
    public RuntimeToolInvoker(Supplier<ToolRegistry> toolRegistry, WorkflowCaller workflowCaller) {
        this.toolRegistry = toolRegistry;
        this.workflowCaller = workflowCaller;
    }

    @Override
    public String call(ToolBinding binding, Map<String, Object> arguments, ToolCallScope scope) {
        String toolName = binding.name();
        // The scope the run was started with; else the request's user;
        // else the workflow user, who owns no chat.
        ToolCallScope caller = workflowCaller.of(scope)
                .orElseGet(() -> ToolCallScope.detached(UserId.of(WorkflowAgentCalls.WORKFLOW_USER)));
        ToolRegistry registry = toolRegistry.get();
        Tool tool = registry
                .resolve(ToolRequest.of(binding).withCaller(caller))
                .orElseThrow(() -> new IllegalArgumentException(
                        "No tool named '" + toolName + "' is resolvable"
                        + " (known: " + registry.toolNames() + ")"));
        return text(toolName, tool.execute(ToolCall.of("workflow", toolName, arguments)));
    }

    @Override
    public Set<String> toolNames() {
        return toolRegistry.get().toolNames();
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
