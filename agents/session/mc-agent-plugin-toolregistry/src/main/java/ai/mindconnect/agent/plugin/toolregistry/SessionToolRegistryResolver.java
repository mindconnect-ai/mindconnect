package ai.mindconnect.agent.plugin.toolregistry;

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
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * A session's tools from a tool registry: an agent is offered the tools of the
 * registry — the ones the {@code mc-agent-tools-*} modules on the classpath bring —
 * that its {@link ToolBinding}s name and a filter lets through, each resolved for
 * the session's user and one working directory. The filter is asked on every call,
 * by tool name, so it can follow settings that change while the program runs. A
 * name no plugin answers, or a plugin that is not available, is not offered.
 * What a tool throws is a failed result.
 *
 * <p>Closing the resolver closes the registry when it can be closed, as the one
 * {@link #load} makes; give the constructor only a registry it may close.
 */
public final class SessionToolRegistryResolver implements SessionToolResolver, AutoCloseable {

    private final ToolRegistry toolRegistry;
    private final Path workingDirectory;
    private final Predicate<String> offered;

    public SessionToolRegistryResolver(ToolRegistry toolRegistry, Path workingDirectory, Predicate<String> offered) {
        this.toolRegistry = toolRegistry;
        this.workingDirectory = workingDirectory;
        this.offered = offered;
    }

    /**
     * Every plugin on the classpath that {@code offered} lets through, working
     * below {@code workingDirectory} — {@code List.of("bash", "web_search")::contains}
     * for a fixed set. {@code settings} are what the plugins read by key, such as
     * {@code tavilyApiKey} for {@code web_search}; a blank one counts as not set.
     */
    public static SessionToolRegistryResolver load(Path workingDirectory, Map<String, String> settings,
                                                      Predicate<String> offered) {
        MapToolEnvironment.Builder environment = MapToolEnvironment.builder()
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()));
        settings.forEach((key, value) -> {
            if (value != null && !value.isBlank()) environment.string(key, value);
        });
        return new SessionToolRegistryResolver(new SpiToolRegistry(environment.build()), workingDirectory, offered);
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        Optional<ToolCallScope> caller =
                Optional.of(ToolCallScope.ofSession(session.userId(), session.id(), workingDirectory.toString()));
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return agent.tools().stream()
                        .map(binding -> resolve(binding.name()))
                        .flatMap(Optional::stream)
                        .map(Tool::definition)
                        .toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                if (!offered.test(name)) return Optional.empty();
                return toolRegistry.resolve(AgentTool.of(name), caller).map(SessionToolRegistryResolver::failingSoftly);
            }
        };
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

    /** The tool, with what it throws turned into a failed result the model reads. */
    private static Tool failingSoftly(Tool tool) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return tool.definition();
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                try {
                    return tool.execute(call);
                } catch (RuntimeException e) {
                    return ToolOutput.failed(e.getMessage());
                }
            }

            @Override
            public boolean needsApproval() {
                return tool.needsApproval();
            }
        };
    }
}
