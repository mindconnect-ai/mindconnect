package ai.mindconnect.agent.loop.adapter.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

class AgentLoopPluginToolResolverTest {

    private final AtomicReference<Optional<ToolCallScope>> resolvedFor = new AtomicReference<>();

    /** Knows "echo" and "shout", and remembers the caller it resolved for. */
    private final ToolRegistry plugins = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(AgentTool agentTool, Optional<ToolCallScope> scope) {
            resolvedFor.set(scope);
            return knownToolNames().contains(agentTool.name()) ? Optional.of(tool(agentTool.name())) : Optional.empty();
        }

        @Override
        public Set<String> knownToolNames() {
            return new java.util.LinkedHashSet<>(List.of("echo", "shout"));
        }
    };

    @Test
    void offersTheToolsTheFilterLetsThrough() {
        AgentLoopPluginToolResolver resolver = new AgentLoopPluginToolResolver(plugins, List.of("echo", "missing")::contains);

        assertThat(resolver.toolDefinition()).containsExactly(
                new ToolDefinition("echo", "The echo tool.", Map.of("type", "object")));
        assertThat(resolver.resolve("shout")).isEmpty();
        assertThat(resolver.resolve("missing")).isEmpty();
    }

    @Test
    void theFilterIsAskedOnEveryCall() {
        AtomicBoolean shoutAllowed = new AtomicBoolean(false);
        AgentLoopPluginToolResolver resolver = new AgentLoopPluginToolResolver(plugins,
                name -> name.equals("echo") || shoutAllowed.get());

        assertThat(resolver.toolDefinition()).extracting(ToolDefinition::name).containsExactly("echo");
        shoutAllowed.set(true);
        assertThat(resolver.toolDefinition()).extracting(ToolDefinition::name).containsExactly("echo", "shout");
    }

    @Test
    void aResolvedToolRunsThePluginForNobodyInParticular() {
        AgentLoopPluginToolResolver resolver = new AgentLoopPluginToolResolver(plugins, name -> true);

        assertThat(resolver.resolve("echo"))
                .hasValueSatisfying(tool -> assertThat(tool.execute(new ToolCall("c1", "echo", Map.of("text", "hi"))))
                        .isEqualTo(ToolOutput.ok("echo: hi")));
        assertThat(resolvedFor.get()).isEmpty();
    }

    @Test
    void closingClosesARegistryThatCanBeClosed() {
        AtomicBoolean closed = new AtomicBoolean(false);

        new AgentLoopPluginToolResolver(new ClosableRegistry(() -> closed.set(true)), name -> true).close();

        assertThat(closed).isTrue();
    }

    @Test
    void loadFindsThePluginsOnTheClasspathAndOffersWhatTheFilterAllows() {
        try (AgentLoopPluginToolResolver resolver = AgentLoopPluginToolResolver.load(Path.of("/work"), Map.of("someKey", ""),
                List.of("no_such_tool")::contains)) {
            assertThat(resolver.toolDefinition()).isEmpty();
        }
    }

    /** A registry that knows no tool and says when it is closed. */
    private record ClosableRegistry(Runnable onClose) implements ToolRegistry, AutoCloseable {
        @Override
        public Optional<Tool> resolve(AgentTool agentTool, Optional<ToolCallScope> scope) {
            return Optional.empty();
        }

        @Override
        public void close() {
            onClose.run();
        }
    }

    private static Tool tool(String name) {
        return new Tool() {

            @Override public ToolDefinition definition() {
                return new ToolDefinition(name, "The " + name + " tool.", Map.of("type", "object"));
            }

            @Override public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(execute(call.arguments()));
            }

            public String execute(Map<String, Object> arguments) { return name + ": " + arguments.get("text"); }
        };
    }
}
