package ai.mindconnect.agent.runtime.adapter.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

class AgentRuntimePluginToolResolverTest {

    private final AtomicReference<Optional<ToolCallScope>> resolvedFor = new AtomicReference<>();

    /** Knows "echo" and "broken", and remembers the scope it resolved for. */
    private final ToolRegistry plugins = new ToolRegistry() {
        @Override
        public Optional<Tool> resolve(AgentTool agentTool, Optional<ToolCallScope> scope) {
            resolvedFor.set(scope);
            return switch (agentTool.name()) {
                case "echo" -> Optional.of(tool("echo", arguments -> "echo: " + arguments.get("text")));
                case "broken" -> Optional.of(tool("broken", arguments -> {
                    throw new IllegalStateException("out of order");
                }));
                default -> Optional.empty();
            };
        }
    };

    private final AgentRuntimePluginToolResolver resolver = new AgentRuntimePluginToolResolver(plugins, Path.of("/work"), name -> true);

    @Test
    void offersThePluginToolsTheAgentsBindingsName() {
        AgentDefinition agent = agent(ToolBinding.allOf("echo", "missing"));

        assertThat(resolver.forSession(agent, session()).toolDefinition()).extracting(ToolDefinition::name).containsExactly("echo");
    }

    @Test
    void aToolTheFilterHoldsBackIsNeitherOfferedNorResolved() {
        AtomicBoolean echoAllowed = new AtomicBoolean(false);
        AgentRuntimePluginToolResolver filtered = new AgentRuntimePluginToolResolver(plugins, Path.of("/work"),
                name -> !name.equals("echo") || echoAllowed.get());
        AgentDefinition agent = agent(ToolBinding.allOf("echo"));

        assertThat(filtered.forSession(agent, session()).toolDefinition()).isEmpty();
        assertThat(filtered.forSession(agent, session()).resolve("echo")).isEmpty();
        echoAllowed.set(true);
        assertThat(filtered.forSession(agent, session()).toolDefinition()).extracting(ToolDefinition::name).containsExactly("echo");
    }

    @Test
    void aToolIsResolvedForTheSessionsUserAndTheWorkingDirectory() {
        resolver.forSession(agent(List.of()), session()).resolve("echo");

        assertThat(resolvedFor.get().orElseThrow().userId()).isEqualTo(UserId.of("u1"));
        assertThat(resolvedFor.get().orElseThrow().sessionId()).isEqualTo(SessionId.of("s1"));
        assertThat(resolvedFor.get().orElseThrow().workingDir()).isEqualTo("/work");
    }

    @Test
    void whatThePluginAnswersIsTheResultAndWhatItThrowsAFailedOne() {
        Session session = session();
        AgentDefinition agent = agent(List.of());

        assertThat(resolver.forSession(agent, session).resolve("echo").orElseThrow().execute(call("echo")))
                .isEqualTo(ToolOutput.ok("echo: hi"));
        assertThat(resolver.forSession(agent, session).resolve("broken").orElseThrow().execute(call("broken")))
                .isEqualTo(ToolOutput.failed("out of order"));
    }

    @Test
    void closingClosesARegistryThatCanBeClosed() {
        AtomicBoolean closed = new AtomicBoolean();

        new AgentRuntimePluginToolResolver(new ClosableRegistry(() -> closed.set(true)), Path.of("/work"), name -> true).close();

        assertThat(closed).isTrue();
    }

    @Test
    void loadFindsThePluginsOnTheClasspath() {
        try (AgentRuntimePluginToolResolver loaded = AgentRuntimePluginToolResolver.load(Path.of("/work"), Map.of("someKey", ""),
                name -> true)) {
            assertThat(loaded.forSession(agent(ToolBinding.allOf("no_such_tool")), session()).toolDefinition()).isEmpty();
        }
    }

    private static AgentDefinition agent(List<ToolBinding> tools) {
        return new AgentDefinition("assistant", "", "", ModelSettings.NONE, tools, 10, Map.of());
    }

    private static Session session() {
        return new Session(SessionId.of("s1"), UserId.of("u1"), null, agent(List.of()), Map.of(), Instant.now());
    }

    private static ToolCall call(String name) {
        return new ToolCall("c1", name, Map.of("text", "hi"));
    }

    private static Tool tool(String name, java.util.function.Function<Map<String, Object>, String> answer) {
        return new Tool() {

            @Override public ToolDefinition definition() {
                return new ToolDefinition(name, "The " + name + " tool.", Map.of("type", "object"));
            }

            @Override public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok(execute(call.arguments()));
            }

            public String execute(Map<String, Object> arguments) { return answer.apply(arguments); }
        };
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
}
