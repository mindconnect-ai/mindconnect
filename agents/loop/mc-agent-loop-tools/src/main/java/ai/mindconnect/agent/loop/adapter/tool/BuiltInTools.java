package ai.mindconnect.agent.loop.adapter.tool;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Setting;

/**
 * Our tools — bash, files, web, whatever the {@code mc-agent-tools-*} modules on the classpath
 * bring — working below one directory, handed to a builder:
 *
 * <pre>{@code
 * new SessionRuntimeBuilder()
 *         .builtInTools(BuiltInTools.in(workspace))
 *         .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
 * }</pre>
 *
 * <p>An agent is offered the tools it names; {@link #only} is for a loop that names no agent,
 * which may otherwise use every tool there is. What the tools read — an API key — are settings,
 * typed constants of the tool ({@code WebSearchToolFactory.API_KEY}), given to the builder; one not
 * given has its default, and a tool that cannot work without it is not offered.
 */
public final class BuiltInTools {

    private final Path workspace;
    private final Predicate<String> offered;

    private BuiltInTools(Path workspace, Predicate<String> offered) {
        this.workspace = workspace;
        this.offered = offered;
    }

    /**
     * Every tool on the classpath, a file tool working below {@code workspace} — in a session, below the
     * session's working directory when it has one.
     */
    public static BuiltInTools in(Path workspace) {
        return new BuiltInTools(workspace, name -> true);
    }

    /**
     * Every tool on the classpath, for sessions that each name their working directory: a file tool works
     * there, and in a session without one, or in a loop, below the user's home.
     */
    public static BuiltInTools all() {
        return new BuiltInTools(null, name -> true);
    }

    /** Only the tools of these names: for a loop that names no agent, which would otherwise be offered all. */
    public BuiltInTools only(String... names) {
        return new BuiltInTools(workspace, Set.of(names)::contains);
    }

    /**
     * The tools as a loop's resolver, each reading its settings through {@code settings}: what the
     * builders call with the settings they were given. Closing the resolver closes the tools.
     */
    public ToolRegistryResolver resolver(Function<Setting<?>, Object> settings) {
        JsonMapperFactory json = new JsonMapperFactory(List.of());
        ToolEnvironment environment = new ToolEnvironment() {
            @Override
            public <T> Optional<T> get(Class<T> type) {
                return type.isInstance(json) ? Optional.of(type.cast(json)) : Optional.empty();
            }

            @Override
            public Optional<String> getString(String key) {
                return ToolRegistryResolver.BASE_DIRECTORY.equals(key) && workspace != null
                        ? Optional.of(workspace.toString()) : Optional.empty();
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> T setting(Setting<T> setting) {
                return (T) settings.apply(setting);
            }
        };
        return new ToolRegistryResolver(new SpiToolRegistry(environment), offered);
    }
}
