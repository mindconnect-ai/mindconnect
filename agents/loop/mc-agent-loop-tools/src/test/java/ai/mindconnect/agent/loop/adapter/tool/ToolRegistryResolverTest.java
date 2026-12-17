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
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

class ToolRegistryResolverTest {

    private final AtomicReference<Optional<ToolCallScope>> resolvedFor = new AtomicReference<>();

    /** Knows "echo" and "shout", and remembers the caller it resolved for. */
    private final ToolRegistry plugins = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(ToolRequest request) {
            ToolBinding binding = request.binding();
            Optional<ToolCallScope> scope = request.caller();
            resolvedFor.set(scope);
            return toolNames().contains(binding.name()) ? Optional.of(tool(binding.name())) : Optional.empty();
        }

        @Override
        public Set<String> toolNames() {
            return new java.util.LinkedHashSet<>(List.of("echo", "shout"));
        }
    };

    @Test
    void offersTheToolsTheFilterLetsThrough() {
        ToolRegistryResolver resolver = new ToolRegistryResolver(plugins, List.of("echo", "missing")::contains);

        assertThat(resolver.toolDefinitions()).containsExactly(
                new ToolDefinition("echo", "The echo tool.", Map.of("type", "object")));
        assertThat(resolver.resolve("shout")).isEmpty();
        assertThat(resolver.resolve("missing")).isEmpty();
    }

    @Test
    void theFilterIsAskedOnEveryCall() {
        AtomicBoolean shoutAllowed = new AtomicBoolean(false);
        ToolRegistryResolver resolver = new ToolRegistryResolver(plugins,
                name -> name.equals("echo") || shoutAllowed.get());

        assertThat(resolver.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("echo");
        shoutAllowed.set(true);
        assertThat(resolver.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("echo", "shout");
    }

    @Test
    void aResolvedToolRunsThePluginForNobodyInParticular() {
        ToolRegistryResolver resolver = new ToolRegistryResolver(plugins, name -> true);

        assertThat(resolver.resolve("echo"))
                .hasValueSatisfying(tool -> assertThat(tool.execute(ToolCall.of("c1", "echo", Map.of("text", "hi"))))
                        .isEqualTo(ToolOutput.ok("echo: hi")));
        assertThat(resolvedFor.get()).isEmpty();
    }

    @Test
    void toolsMadeForACallerAreResolvedForThatCaller() {
        ToolCallScope caller = new ToolCallScope(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                ai.mindconnect.agent.loop.domain.SessionDirectories.of(java.nio.file.Path.of("/work/owls")));
        ToolResolver forCaller = new ToolRegistryResolver(plugins, List.of("echo")::contains).forCaller(caller);

        assertThat(forCaller.toolDefinitions()).extracting(ToolDefinition::name).containsExactly("echo");
        assertThat(forCaller.resolve("echo")).isPresent();
        assertThat(resolvedFor.get()).contains(caller);
        assertThat(forCaller.resolve("shout")).isEmpty();
    }

    @Test
    void closingClosesARegistryThatCanBeClosed() {
        AtomicBoolean closed = new AtomicBoolean(false);

        new ToolRegistryResolver(new ClosableRegistry(() -> closed.set(true)), name -> true).close();

        assertThat(closed).isTrue();
    }

    @Test
    void builtInToolsFindThePluginsOnTheClasspathAndOfferOnlyTheNamedOnes() {
        try (ToolRegistryResolver resolver = BuiltInTools.in(Path.of("/work")).only("no_such_tool")
                .resolver(setting -> setting.defaultValue())) {
            assertThat(resolver.toolDefinitions()).isEmpty();
        }
    }

    /** A registry that knows no tool and says when it is closed. */
    private record ClosableRegistry(Runnable onClose) implements ToolRegistry, AutoCloseable {
        @Override
        public Optional<Tool> resolve(ToolRequest request) {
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
