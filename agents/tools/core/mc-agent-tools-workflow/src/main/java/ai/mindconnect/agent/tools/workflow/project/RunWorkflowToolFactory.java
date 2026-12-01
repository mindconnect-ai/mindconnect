package ai.mindconnect.agent.tools.workflow.project;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tools.workflow.step.CallerLimits;
import ai.mindconnect.jackson.JsonMapperFactory;

import java.util.Optional;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Makes {@code run_workflow}. The binding names what the caller may use: its
 * tool bindings ({@link ProjectWorkflowFiles#CALLER_TOOLS}) and its callable
 * agents. Without them the workflows reach no tool and no agent — what a file
 * from a repository gets is decided by the agent that runs it, never by the
 * file. Nothing in the runtime binds the tool by itself or fills those in at
 * present: an agent gets it by naming it among its tools, and then its
 * workflows run only the steps that compute.
 */
public final class RunWorkflowToolFactory implements ToolFactory {

    private JsonMapperFactory json;

    @Override
    public String name() {
        return ProjectWorkflowFiles.TOOL;
    }

    @Override
    public String group() {
        return "workflow";
    }

    @Override
    public void bind(ToolEnvironment env) {
        this.json = env.require(JsonMapperFactory.class);
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        if (binding == null) {
            return new RunWorkflowTool(caller.orElse(null), CallerLimits.none(), json);
        }
        List<ToolBinding> tools = new ArrayList<>();
        if (binding.overrides().get(ProjectWorkflowFiles.CALLER_TOOLS) instanceof Collection<?> raw) {
            for (Object entry : raw) {
                ToolBinding allowed = ProjectWorkflowFiles.fromCallerTool(entry);
                if (allowed != null) tools.add(allowed);
            }
        }
        Set<String> agents = new LinkedHashSet<>();
        if (binding.overrides().get(ProjectWorkflowFiles.CALLER_AGENTS) instanceof Collection<?> raw) {
            raw.forEach(v -> agents.add(String.valueOf(v)));
        }
        return new RunWorkflowTool(caller.orElse(null), CallerLimits.of(tools, agents), json);
    }
}
