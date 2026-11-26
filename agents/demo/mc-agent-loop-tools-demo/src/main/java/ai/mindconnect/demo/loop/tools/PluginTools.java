package ai.mindconnect.demo.loop.tools;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.function.FunctionTool;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.MapToolEnvironment;
import ai.mindconnect.agent.tool.SpiToolRegistry;
import ai.mindconnect.agent.tool.Tool;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The tool plugins on the classpath, as tools the loop runs. The tool SPI finds
 * every plugin; the environment gives them what they ask for, here the mapper
 * factory and the Tavily key {@code web_search} needs.
 */
final class PluginTools implements AutoCloseable {

    private final SpiToolRegistry plugins;

    PluginTools(String tavilyKey) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        if (!tavilyKey.isBlank()) {
            environment.string(WebSearchToolFactory.TAVILY_API_KEY, tavilyKey);
        }
        this.plugins = new SpiToolRegistry(environment.build());
    }

    /** The named tools that are there, working below {@code workspace}; a missing one is left out. */
    List<FunctionTool> resolve(List<String> names, Path workspace) {
        ToolCallScope scope = ToolCallScope.ofSession(UserId.of("demo"), SessionId.random(), workspace.toString());
        return names.stream()
                .map(name -> plugins.resolve(AgentTool.of(name), scope))
                .flatMap(Optional::stream)
                .map(PluginTools::functionTool)
                .toList();
    }

    @Override
    public void close() {
        plugins.close();
    }

    /** A plugin's tool as one the loop runs: its description for the model, its execute for the call. */
    private static FunctionTool functionTool(Tool tool) {
        return new FunctionTool(new ToolDefinition(tool.name(), tool.description(), tool.parametersSchema()),
                tool::execute);
    }
}
