package ai.mindconnect.agent.loop.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * The loop's tools from a tool registry: the tools the registry knows — the
 * ones the {@code mc-agent-tools-*} modules on the classpath bring — that a
 * filter lets through. A registry's tool is a loop tool already; the loop has no
 * caller, so the tools are made for nobody in particular, and a file tool
 * works below the base directory its environment names. The filter is asked
 * on every call, by tool name, so it can follow settings that change while
 * the program runs; a tool no plugin answers, or one that is not available,
 * is not offered.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the
 * one {@link #load} makes, and with it what the plugins hold for the
 * resolver's lifetime, such as the connections of MCP tools; give the
 * constructor only a registry it may close.
 */
public final class ToolRegistryResolver implements ToolResolver, AutoCloseable {

    /** The environment key the file tools take their base directory from. */
    static final String BASE_DIRECTORY = "defaultBaseDir";

    private final ToolRegistry plugins;
    private final Predicate<String> offered;

    public ToolRegistryResolver(ToolRegistry plugins, Predicate<String> offered) {
        this.plugins = plugins;
        this.offered = offered;
    }

    /**
     * The tools of every plugin on the classpath that {@code offered} lets
     * through, working below {@code workingDir} — {@code List.of("bash", "file_read")::contains}
     * for a fixed set. {@code settings} are what the plugins read by key, such
     * as {@code tavilyApiKey} for {@code web_search}; a blank one counts as not set.
     */
    public static ToolRegistryResolver load(Path workingDir, Map<String, String> settings, Predicate<String> offered) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()))
                .string(BASE_DIRECTORY, workingDir.toString());
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        return new ToolRegistryResolver(new SpiToolRegistry(environment.build()), offered);
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return plugins.knownToolNames().stream()
                .map(this::resolve)
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        if (!offered.test(name)) return Optional.empty();
        return plugins.resolve(AgentTool.of(name), Optional.empty());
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
}
