package ai.mindconnect.demo.runtime;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.ToolDefinition;
import ai.mindconnect.agent.runtime.api.domain.ToolOutput;
import ai.mindconnect.agent.runtime.api.port.out.Tool;
import ai.mindconnect.agent.runtime.api.port.out.ToolResolver;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.MapToolEnvironment;
import ai.mindconnect.agent.tool.SpiToolRegistry;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * Our tool plugins as the runtime's {@link ToolResolver}: the plugins on the
 * classpath, found through the tool SPI, offered to an agent as far as its
 * {@link ToolBinding}s name them, working below one directory.
 */
final class PluginTools implements ToolResolver, AutoCloseable {

    private final SpiToolRegistry plugins;
    private final Path workingDir;

    /** @param settings what the plugins read by key, such as {@code tavilyApiKey}; a blank one counts as not set */
    PluginTools(Path workingDir, Map<String, String> settings) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        this.plugins = new SpiToolRegistry(environment.build());
        this.workingDir = workingDir;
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
        return plugins.resolve(AgentTool.of(toolName), scope).map(PluginTools::runtimeTool);
    }

    @Override
    public void close() {
        plugins.close();
    }

    private static Tool runtimeTool(ai.mindconnect.agent.tool.Tool plugin) {
        ToolDefinition definition = new ToolDefinition(plugin.name(), plugin.description(), plugin.parametersSchema());
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ai.mindconnect.agent.runtime.api.domain.ToolCall call, Session session) {
                try {
                    return ToolOutput.ok(plugin.execute(call.arguments()));
                } catch (RuntimeException e) {
                    return ToolOutput.failed(e.getMessage());
                }
            }
        };
    }
}
