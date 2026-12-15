package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.service.FileRootedToolFactory;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.common.env.InheritedEnvironment;
import ai.mindconnect.plugin.setting.Setting;

import java.util.List;
import java.util.Optional;

public final class BashToolFactory extends FileRootedToolFactory {

    /**
     * The names of environment variables a {@code bash} command inherits beyond what any command needs
     * ({@code PATH}, {@code HOME}, locale, proxies — see {@link InheritedEnvironment}), such as
     * {@code GH_TOKEN}; every other variable of the server stays behind. On a server it is
     * {@code mindconnect.tools.bash.inherited-variables}.
     */
    public static final Setting<List<String>> INHERITED_VARIABLES = Setting.list("tools.bash.inherited-variables",
            "the server's environment variables a bash command inherits beyond PATH, HOME, locale and proxies")
            .defaultsTo(List.of());

    private InheritedEnvironment inheritedEnvironment = InheritedEnvironment.standard();

    @Override public String name() { return BashTool.NAME; }

    @Override public String group() { return "files"; }

    @Override public void bind(ToolEnvironment env) {
        super.bind(env);
        this.inheritedEnvironment = InheritedEnvironment.of(env.getSetting(INHERITED_VARIABLES));
    }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        // A bound workspace provider that runs commands: bash goes into its container.
        Optional<CommandRunner> runner = caller.flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, binding)));
        if (runner.isPresent()) {
            return new RemoteBashTool(runner.get());
        }
        return new BashTool(FileRootedToolFactory.roots(caller, binding, defaultBaseDir),
                caller.flatMap(ToolCallScope::sessionId).orElse(null), inheritedEnvironment);
    }
}
