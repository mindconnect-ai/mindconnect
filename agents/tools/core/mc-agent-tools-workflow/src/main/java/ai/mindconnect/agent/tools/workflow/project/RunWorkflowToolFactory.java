package ai.mindconnect.agent.tools.workflow.project;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.workflow.ScopeHandOver;
import ai.mindconnect.workflow.execution.ThreadHandOver;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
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
 * file. In a session that works in a project with workflows, the workflow
 * starter's {@code ProjectWorkflowPlugin} fills them in from the agent's
 * bindings and the permission rules.
 */
public final class RunWorkflowToolFactory implements ToolProvider {

    private JsonMapperFactory json;

    private ThreadHandOver handOver = ThreadHandOver.NONE;

    @Override
    public Set<String> toolNames() { return Set.of(ProjectWorkflowFiles.TOOL); }

    @Override
    public String group() {
        return "workflow";
    }

    @Override
    public void bind(ToolEnvironment env) {
        this.json = env.get(JsonMapperFactory.class);
        this.handOver = ScopeHandOver.of(env.find(ScopeSupplier.class));
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        if (request.binding() == null) {
            return Optional.of(new RunWorkflowTool(request.caller().orElse(null), CallerLimits.none(), handOver, json));
        }
        List<ToolBinding> tools = new ArrayList<>();
        if (request.binding().overrides().get(ProjectWorkflowFiles.CALLER_TOOLS) instanceof Collection<?> raw) {
            for (Object entry : raw) {
                ToolBinding allowed = ProjectWorkflowFiles.fromCallerTool(entry);
                if (allowed != null) tools.add(allowed);
            }
        }
        Set<String> agents = new LinkedHashSet<>();
        if (request.binding().overrides().get(ProjectWorkflowFiles.CALLER_AGENTS) instanceof Collection<?> raw) {
            raw.forEach(v -> agents.add(String.valueOf(v)));
        }
        return Optional.of(new RunWorkflowTool(request.caller().orElse(null), CallerLimits.of(tools, agents), handOver, json));
    }
}
