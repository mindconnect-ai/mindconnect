package ai.mindconnect.agent.loop.adapter.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.tool.AgentTool;
import ai.mindconnect.agent.tool.Tool;
import ai.mindconnect.agent.tool.ToolCallScope;
import ai.mindconnect.agent.tool.ToolRegistry;

class PluginToolResolverTest {

    private static final ToolCallScope SCOPE = ToolCallScope.ofSession(UserId.of("u"), SessionId.of("s"), "/work");

    private final AtomicReference<ToolCallScope> resolvedFor = new AtomicReference<>();

    /** Knows "echo" only, and remembers the scope it resolved for. */
    private final ToolRegistry plugins = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(AgentTool agentTool, ToolCallScope scope) {
            resolvedFor.set(scope);
            return agentTool.name().equals("echo") ? Optional.of(echo()) : Optional.empty();
        }
    };

    @Test
    void offersTheNamedToolsThePluginsHave() {
        PluginToolResolver resolver = new PluginToolResolver(plugins, SCOPE, List.of("echo", "missing"));

        assertThat(resolver.tools()).containsExactly(
                new ToolDefinition("echo", "Says it back.", Map.of("type", "object")));
        assertThat(resolver.resolve("missing")).isEmpty();
    }

    @Test
    void aResolvedToolRunsThePlugin() {
        PluginToolResolver resolver = new PluginToolResolver(plugins, SCOPE, List.of("echo"));

        assertThat(resolver.resolve("echo"))
                .hasValueSatisfying(tool -> assertThat(tool.execute(Map.of("text", "hi"))).isEqualTo("you said hi"));
    }

    @Test
    void thePluginsAreResolvedForTheScopeGiven() {
        new PluginToolResolver(plugins, SCOPE, List.of("echo"));

        assertThat(resolvedFor.get()).isSameAs(SCOPE);
    }

    @Test
    void closingClosesARegistryThatCanBeClosed() {
        AtomicReference<Boolean> closed = new AtomicReference<>(false);
        ClosableRegistry closable = new ClosableRegistry(() -> closed.set(true));

        new PluginToolResolver(closable, SCOPE, List.of("echo")).close();

        assertThat(closed.get()).isTrue();
    }

    @Test
    void loadFindsThePluginsOnTheClasspathAndLeavesOutWhatIsNotThere() {
        try (PluginToolResolver resolver = PluginToolResolver.load(Path.of("/work"), Map.of("someKey", ""),
                List.of("no_such_tool"))) {
            assertThat(resolver.tools()).isEmpty();
        }
    }

    /** A registry that knows no tool and says when it is closed. */
    private record ClosableRegistry(Runnable onClose) implements ToolRegistry, AutoCloseable {
        @Override
        public Optional<Tool> resolve(AgentTool agentTool, ToolCallScope scope) {
            return Optional.empty();
        }

        @Override
        public void close() {
            onClose.run();
        }
    }

    private static Tool echo() {
        return new Tool() {
            @Override public String name() { return "echo"; }
            @Override public String description() { return "Says it back."; }
            @Override public Map<String, Object> parametersSchema() { return Map.of("type", "object"); }
            @Override public String execute(Map<String, Object> arguments) { return "you said " + arguments.get("text"); }
        };
    }
}
