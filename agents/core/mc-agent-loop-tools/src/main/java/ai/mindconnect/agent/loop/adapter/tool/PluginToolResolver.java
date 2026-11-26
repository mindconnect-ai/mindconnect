package ai.mindconnect.agent.loop.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.MapToolEnvironment;
import ai.mindconnect.agent.tool.SpiToolRegistry;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tool.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The loop's tools from our tool plugins: the named tools of a tool registry,
 * resolved once for the scope they work in — its user and working directory.
 * A name no plugin answers is left out, as the registry leaves out a plugin
 * that is not available.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the
 * one {@link #load} makes; give the constructor only a registry it may close.
 */
public final class PluginToolResolver implements ToolResolver, AutoCloseable {

    private final ToolRegistry plugins;
    private final ToolResolver resolved;

    public PluginToolResolver(ToolRegistry plugins, ToolCallScope scope, List<String> names) {
        this.plugins = plugins;
        this.resolved = ToolResolver.of(names.stream()
                .map(name -> plugins.resolve(AgentTool.of(name), scope))
                .flatMap(Optional::stream)
                .map(PluginToolResolver::loopTool)
                .toList());
    }

    /**
     * The named tools of every plugin on the classpath, working below
     * {@code workingDir}. {@code settings} are what the plugins read by key,
     * such as {@code tavilyApiKey} for {@code web_search}; a blank one counts
     * as not set.
     */
    public static PluginToolResolver load(Path workingDir, Map<String, String> settings, List<String> names) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("local"), SessionId.random(), workingDir.toString());
        return new PluginToolResolver(new SpiToolRegistry(environment.build()), scope, names);
    }

    @Override
    public List<ToolDefinition> tools() {
        return resolved.tools();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return resolved.resolve(name);
    }

    @Override
    public void close() {
        if (plugins instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                throw new IllegalStateException("Closing the tool registry failed", e);
            }
        }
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
