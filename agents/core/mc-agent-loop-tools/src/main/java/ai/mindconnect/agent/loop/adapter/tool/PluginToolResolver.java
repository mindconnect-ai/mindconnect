package ai.mindconnect.agent.loop.adapter.tool;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tool.ToolRegistry;

/**
 * The loop's tools from our tool plugins: the named tools of a tool registry,
 * resolved once for the scope they work in — its user and working directory.
 * A name no plugin answers is left out, as the registry leaves out a plugin
 * that is not available.
 */
public final class PluginToolResolver implements ToolResolver {

    private final ToolResolver resolved;

    public PluginToolResolver(ToolRegistry plugins, ToolCallScope scope, List<String> names) {
        this.resolved = ToolResolver.of(names.stream()
                .map(name -> plugins.resolve(AgentTool.of(name), scope))
                .flatMap(Optional::stream)
                .map(PluginToolResolver::loopTool)
                .toList());
    }

    @Override
    public List<ToolDefinition> tools() {
        return resolved.tools();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return resolved.resolve(name);
    }

    private static Tool loopTool(ai.mindconnect.agent.tool.Tool plugin) {
        return new Tool() {
            private final ToolDefinition definition =
                    new ToolDefinition(plugin.name(), plugin.description(), plugin.parametersSchema());

            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public String execute(Map<String, Object> arguments) {
                return plugin.execute(arguments);
            }
        };
    }
}
