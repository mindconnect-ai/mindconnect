package ai.mindconnect.agent.loop.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The loop's tools from our tool plugins: the tools of a tool registry that a
 * filter lets through, for the scope they work in — its user and working
 * directory. The filter is asked on every call, by tool name, so it can follow
 * settings that change while the program runs; a tool no plugin answers, or
 * one that is not available, is not offered.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the
 * one {@link #load} makes; give the constructor only a registry it may close.
 */
public final class AgentLoopPluginToolResolver implements ToolResolver, AutoCloseable {

    private final ToolRegistry plugins;
    private final ToolCallScope scope;
    private final Predicate<String> offered;

    public AgentLoopPluginToolResolver(ToolRegistry plugins, ToolCallScope scope, Predicate<String> offered) {
        this.plugins = plugins;
        this.scope = scope;
        this.offered = offered;
    }

    /**
     * The tools of every plugin on the classpath that {@code offered} lets
     * through, working below {@code workingDir} — {@code List.of("bash", "file_read")::contains}
     * for a fixed set. {@code settings} are what the plugins read by key, such
     * as {@code tavilyApiKey} for {@code web_search}; a blank one counts as not set.
     */
    public static AgentLoopPluginToolResolver load(Path workingDir, Map<String, String> settings, Predicate<String> offered) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("local"), SessionId.random(), workingDir.toString());
        return new AgentLoopPluginToolResolver(new SpiToolRegistry(environment.build()), scope, offered);
    }

    @Override
    public List<ToolDefinition> toolDefinition() {
        return plugins.knownToolNames().stream()
                .map(this::resolve)
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        if (!offered.test(name)) return Optional.empty();
        return plugins.resolve(AgentTool.of(name), scope).map(AgentLoopPluginToolResolver::loopTool);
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

    private static Tool loopTool(ai.mindconnect.agent.tool.port.out.Tool plugin) {
        return new Tool() {
            private final ToolDefinition definition =
                    new ToolDefinition(plugin.name(), plugin.description(), plugin.parametersSchema());

            @Override
            public ToolDefinition definition() {
                return definition;
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(plugin.execute(call.arguments()));
            }
        };
    }
}
