package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.common.env.InheritedEnvironment;
import ai.mindconnect.plugin.setting.Setting;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class BashToolFactory extends FileRootedToolProvider {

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

    @Override public Set<String> toolNames() { return Set.of(BashTool.NAME); }

    @Override public String group() { return "files"; }

    @Override public void bind(ToolEnvironment env) {
        super.bind(env);
        this.inheritedEnvironment = InheritedEnvironment.of(env.getSetting(INHERITED_VARIABLES));
    }

    @Override public Optional<Tool> create(ToolRequest request) {
        // A bound workspace provider that runs commands: bash goes into its container.
        Optional<CommandRunner> runner = request.caller().flatMap(scope -> workspaces.flatMap(provider -> provider.commands(scope, request.binding())));
        if (runner.isPresent()) {
            return Optional.of(new RemoteBashTool(runner.get()));
        }
        return Optional.of(new BashTool(FileRootedToolProvider.roots(request.caller(), request.binding(), defaultBaseDir),
                request.caller().flatMap(ToolCallScope::sessionId).orElse(null), inheritedEnvironment));
    }
}
