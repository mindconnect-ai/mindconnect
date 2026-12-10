package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;

import java.util.Optional;

public final class BashToolFactory extends FileRootedToolFactory {
    @Override public String name() { return BashTool.NAME; }

    @Override public String group() { return "files"; }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        // A bound workspace provider that runs commands: bash goes into its container.
        Optional<CommandRunner> runner = caller.flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, binding)));
        if (runner.isPresent()) {
            return new RemoteBashTool(runner.get());
        }
        return new BashTool(FileRootedToolFactory.roots(caller, binding, defaultBaseDir), caller.flatMap(ToolCallScope::sessionId).orElse(null));
    }
}
