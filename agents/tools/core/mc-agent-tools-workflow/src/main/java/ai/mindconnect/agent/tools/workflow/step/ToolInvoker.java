package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Map;
import java.util.Set;

/**
 * The seam between the workflow engine and the runtime's tool registry,
 * implemented by the host; steps reach it through {@link ToolInvokers}.
 */
public interface ToolInvoker {

    /**
     * Resolves and executes the tool as {@code binding} configures it — its
     * pins, alias and settings — on behalf of {@code scope}, the user, session
     * and agent the workflow runs for as the host put it on the run
     * ({@link ai.mindconnect.workflow.execution.WorkflowContext#getAttribute(Class)});
     * {@code null} when the run was started for nobody in particular. A step
     * without its caller's binding passes {@link ToolBinding#of(String)}.
     *
     * @throws RuntimeException when the tool doesn't exist or cannot be resolved
     */
    String call(ToolBinding binding, Map<String, Object> arguments, ToolCallScope scope);

    /** The registry's current tool names — used by editors for a picker. */
    default Set<String> knownToolNames() {
        return Set.of();
    }
}
