package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;

import java.util.Optional;

public final class ProcessKillToolFactory implements ToolFactory {

    private Optional<WorkspaceProvider> workspaces = Optional.empty();

    @Override public String name() { return "process_kill"; }
    @Override public String group() { return "files"; }

    @Override public void bind(ToolEnvironment env) {
        this.workspaces = env.get(WorkspaceProvider.class);
    }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        Optional<CommandRunner> runner = caller.flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, agentTool)));
        if (runner.isPresent()) {
            return new RemoteProcessKillTool(runner.get());
        }
        return new ProcessKillTool(caller.map(ToolCallScope::sessionId).orElse(null));
    }
}
