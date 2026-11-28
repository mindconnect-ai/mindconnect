package ai.mindconnect.agent.runtime.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The runtime's tools from our tool plugins: an agent is offered the plugin tools
 * its {@link ToolBinding}s name and a filter lets through, each resolved for the
 * session's user and one working directory. The filter is asked on every call,
 * by tool name, so it can follow settings that change while the program runs. A
 * name no plugin answers, or a plugin that is not available, is not offered.
 * What a tool throws is a failed result.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the one
 * {@link #load} makes; give the constructor only a registry it may close.
 */
public final class AgentRuntimePluginToolResolver implements SessionToolResolver, AutoCloseable {

    private final ToolRegistry plugins;
    private final Path workingDir;
    private final Predicate<String> offered;

    public AgentRuntimePluginToolResolver(ToolRegistry plugins, Path workingDir, Predicate<String> offered) {
        this.plugins = plugins;
        this.workingDir = workingDir;
        this.offered = offered;
    }

    /**
     * Every plugin on the classpath that {@code offered} lets through, working
     * below {@code workingDir} — {@code List.of("bash", "web_search")::contains}
     * for a fixed set. {@code settings} are what the plugins read by key, such as
     * {@code tavilyApiKey} for {@code web_search}; a blank one counts as not set.
     */
    public static AgentRuntimePluginToolResolver load(Path workingDir, Map<String, String> settings,
                                                      Predicate<String> offered) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        return new AgentRuntimePluginToolResolver(new SpiToolRegistry(environment.build()), workingDir, offered);
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), workingDir.toString());
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return agent.tools().stream()
                        .map(binding -> resolve(binding.name()))
                        .flatMap(Optional::stream)
                        .map(Tool::definition)
                        .toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                if (!offered.test(name)) return Optional.empty();
                return plugins.resolve(AgentTool.of(name), scope).map(AgentRuntimePluginToolResolver::runtimeTool);
            }
        };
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

    private static Tool runtimeTool(ai.mindconnect.agent.tool.port.out.Tool plugin) {
        ToolDefinition definition = new ToolDefinition(plugin.name(), plugin.description(), plugin.parametersSchema());
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                try {
                    return ToolOutput.ok(plugin.execute(call.arguments()));
                } catch (RuntimeException e) {
                    return ToolOutput.failed(e.getMessage());
                }
            }
        };
    }
}
