package ai.mindconnect.agent.runtime.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.ToolCall;
import ai.mindconnect.agent.runtime.api.domain.ToolDefinition;
import ai.mindconnect.agent.runtime.api.domain.ToolOutput;
import ai.mindconnect.agent.runtime.api.port.out.Tool;
import ai.mindconnect.agent.runtime.api.port.out.ToolResolver;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.MapToolEnvironment;
import ai.mindconnect.agent.tool.SpiToolRegistry;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tool.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The runtime's tools from our tool plugins: an agent is offered the plugin tools
 * its {@link ToolBinding}s name, each resolved for the session's user and one
 * working directory. A name no plugin answers, or a plugin that is not
 * available, is not offered. What a tool throws is a failed result.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the one
 * {@link #load} makes; give the constructor only a registry it may close.
 */
public final class PluginToolResolver implements ToolResolver, AutoCloseable {

    private final ToolRegistry plugins;
    private final Path workingDir;

    public PluginToolResolver(ToolRegistry plugins, Path workingDir) {
        this.plugins = plugins;
        this.workingDir = workingDir;
    }

    /**
     * Every plugin on the classpath, working below {@code workingDir}.
     * {@code settings} are what the plugins read by key, such as
     * {@code tavilyApiKey} for {@code web_search}; a blank one counts as not set.
     */
    public static PluginToolResolver load(Path workingDir, Map<String, String> settings) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        return new PluginToolResolver(new SpiToolRegistry(environment.build()), workingDir);
    }

    @Override
    public List<ToolDefinition> tools(AgentDefinition agent, Session session) {
        return agent.tools().stream()
                .map(binding -> resolve(binding.name(), agent, session))
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    @Override
    public Optional<Tool> resolve(String toolName, AgentDefinition agent, Session session) {
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), workingDir.toString());
        return plugins.resolve(AgentTool.of(toolName), scope).map(PluginToolResolver::runtimeTool);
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

    private static Tool runtimeTool(ai.mindconnect.agent.tool.Tool plugin) {
        ToolDefinition definition = new ToolDefinition(plugin.name(), plugin.description(), plugin.parametersSchema());
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ToolCall call, Session session) {
                try {
                    return ToolOutput.ok(plugin.execute(call.arguments()));
                } catch (RuntimeException e) {
                    return ToolOutput.failed(e.getMessage());
                }
            }
        };
    }
}
