package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;

import java.util.Optional;
import java.util.Set;

public final class ProcessKillToolFactory implements ToolProvider {

    private Optional<WorkspaceProvider> workspaces = Optional.empty();

    @Override public Set<String> toolNames() { return Set.of(ProcessKillTool.NAME); }
    @Override public String group() { return "files"; }

    @Override public void bind(ToolEnvironment env) {
        this.workspaces = env.find(WorkspaceProvider.class);
    }

    @Override public Optional<Tool> create(ToolRequest request) {
        Optional<CommandRunner> runner = request.caller().flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, request.binding())));
        if (runner.isPresent()) {
            return Optional.of(new RemoteProcessKillTool(runner.get()));
        }
        return Optional.of(new ProcessKillTool(request.caller().flatMap(ToolCallScope::sessionId).orElse(null)));
    }
}
