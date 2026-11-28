package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;

import java.util.Optional;

public final class BashToolFactory extends FileRootedToolFactory {
    @Override public String name() { return "bash"; }

    @Override public String group() { return "files"; }

    @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
        // A bound workspace provider that runs commands: bash goes into its container.
        Optional<CommandRunner> runner = caller.flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, agentTool)));
        if (runner.isPresent()) {
            return new RemoteBashTool(runner.get());
        }
        return new BashTool(BaseDirs.roots(caller, agentTool, defaultBaseDir), caller.map(ToolCallScope::sessionId).orElse(null));
    }
}
