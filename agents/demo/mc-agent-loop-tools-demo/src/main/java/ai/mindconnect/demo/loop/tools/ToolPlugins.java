package ai.mindconnect.demo.loop.tools;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.tool.PluginToolResolver;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.MapToolEnvironment;
import ai.mindconnect.agent.tool.SpiToolRegistry;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The tool plugins on the classpath. The tool SPI finds every plugin; the
 * environment gives them what they ask for, here the mapper factory and the
 * Tavily key {@code web_search} needs.
 */
final class ToolPlugins implements AutoCloseable {

    private final SpiToolRegistry plugins;

    ToolPlugins(String tavilyKey) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        if (!tavilyKey.isBlank()) {
            environment.string(WebSearchToolFactory.TAVILY_API_KEY, tavilyKey);
        }
        this.plugins = new SpiToolRegistry(environment.build());
    }

    /** The named tools that are there, working below {@code workspace}; a missing one is left out. */
    ToolResolver resolve(List<String> names, Path workspace) {
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("demo"), SessionId.random(), workspace.toString());
        return new PluginToolResolver(plugins, scope, names);
    }

    @Override
    public void close() {
        plugins.close();
    }
}
