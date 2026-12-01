package ai.mindconnect.agent.loop.adapter.tool;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * The loop's tools from a tool registry: the tools the registry knows — the
 * ones the {@code mc-agent-tools-*} modules on the classpath bring — that a
 * filter lets through. A registry's tool is a loop tool already; the loop has no
 * caller, so the tools are made for nobody in particular, and a file tool
 * works below the base directory its environment names — unless they are made
 * for a caller, as a session does ({@link #forCaller}). The filter is asked
 * on every call, by tool name, so it can follow settings that change while
 * the program runs; a tool no plugin answers, or one that is not available,
 * is not offered.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the
 * one {@link BuiltInTools} makes, and with it what the plugins hold for the
 * resolver's lifetime, such as the connections of MCP tools; give the
 * constructor only a registry it may close.
 */
public final class ToolRegistryResolver implements ToolResolver, AutoCloseable {

    /** The environment key the file tools take their base directory from. */
    static final String BASE_DIRECTORY = "defaultBaseDir";

    private final ToolRegistry toolRegistry;
    private final Predicate<String> offered;

    public ToolRegistryResolver(ToolRegistry toolRegistry, Predicate<String> offered) {
        this.toolRegistry = toolRegistry;
        this.offered = offered;
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return toolDefinitions(Optional.empty());
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return resolve(name, Optional.empty());
    }

    /**
     * The same tools made for one caller: a file tool works in the caller's
     * working directory when it has one, else below the environment's base
     * directory. What a session hands its tools; closing stays with this resolver.
     */
    public ToolResolver forCaller(ToolCallScope caller) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return ToolRegistryResolver.this.toolDefinitions(Optional.of(caller));
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return ToolRegistryResolver.this.resolve(name, Optional.of(caller));
            }
        };
    }

    private List<ToolDefinition> toolDefinitions(Optional<ToolCallScope> caller) {
        return toolRegistry.knownToolNames().stream()
                .map(name -> resolve(name, caller))
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    private Optional<Tool> resolve(String name, Optional<ToolCallScope> caller) {
        if (!offered.test(name)) return Optional.empty();
        return toolRegistry.resolve(ToolBinding.of(name), caller);
    }

    @Override
    public void close() {
        if (toolRegistry instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                throw new IllegalStateException("Closing the tool registry failed", e);
            }
        }
    }
}
