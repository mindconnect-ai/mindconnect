package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolProviderSource;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

class ToolRegistryPluginTest {

    /**
     * The tool catalog unwraps the registry to list the tools an operator
     * switched off. A layer on top of the settings hid them: the row was
     * gone, and with it the only way to switch the tool on again.
     */
    @Test
    void the_operators_settings_stay_outermost_when_a_plugin_layers_the_registry() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            ToolRegistry[] beneathTheLayer = new ToolRegistry[1];
            registry.provide(ToolRepository.class, InMemorySettings::new);
            registry.add(new ToolRegistryPlugin());
            registry.contribute(ToolRegistryPlugin.Layer.class, tools -> {
                beneathTheLayer[0] = tools;
                return tools;
            });
            registry.start();

            ToolRegistry effective = registry.get(ToolRegistry.class);

            assertThat(effective).isInstanceOf(OverlayToolRegistry.class);
            assertThat(((OverlayToolRegistry) effective).source()).isSameAs(beneathTheLayer[0]);
        }
    }

    /**
     * A session's MCP connections are pooled under its id and reused from
     * turn to turn; they are let go when the session is deleted, not when the
     * gateway's idle timeout finally notices.
     */
    @Test
    void a_deleted_session_releases_its_tools_and_an_ended_turn_does_not() {
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            List<SessionId> released = new ArrayList<>();
            registry.add(new ToolRegistryPlugin());
            registry.contribute(ToolRegistryPlugin.Layer.class, tools -> new ToolRegistry() {
                @Override
                public Optional<Tool> resolve(ToolRequest request) {
                    ToolBinding binding = request.binding();
                    Optional<ToolCallScope> caller = request.caller();
                    return tools.resolve(new ToolRequest(binding, caller));
                }

                @Override
                public void releaseSession(SessionId sessionId) {
                    released.add(sessionId);
                }
            });
            registry.start();
            Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.now());
            Turn turn = new Turn(TurnId.of("t1"), Optional.empty(), session.id(), null, TurnStatus.COMPLETED, List.of(), Optional.empty(), Optional.empty());

            registry.run(SessionHook.TURN_END, new AgentContext(session, null, turn.id()), context -> turn);
            registry.run(SessionHook.TURN_END, new AgentContext(session, null, TurnId.of("t2")), context -> turn);
            assertThat(released).isEmpty();

            registry.all(SessionCleanup.class).forEach(cleanup -> cleanup.onDeleted(session));
            assertThat(released).containsExactly(session.id());
        }
    }

    /** The registry stops its warm-up and lets go of what its tools hold when the runtime closes. */
    @Test
    void closing_the_runtime_closes_the_tools() {
        ClosingTool tool = new ClosingTool();
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.add(new ToolRegistryPlugin());
            registry.contribute(ToolProvider.class, tool);
            registry.start();
            assertThat(registry.get(ToolRegistry.class).toolNames()).contains("closing");
        }

        assertThat(tool.closed).isTrue();
    }

    /** A source's tools are made when the registry is first asked for, after the contributed factories. */
    @Test
    void a_source_is_asked_once_when_the_registry_is_made_and_its_tools_follow_the_contributed_ones() {
        List<String> asked = new ArrayList<>();
        try (PluginRegistry registry = new DefaultPluginRegistry()) {
            registry.add(new ToolRegistryPlugin());
            registry.contribute(ToolProviderSource.class, () -> {
                asked.add("source");
                return List.of(new ClosingTool("late"));
            });
            registry.contribute(ToolProvider.class, new ClosingTool("early"));
            registry.set(ToolRegistryPlugin.WARM_UP_AT_START, false);
            registry.start();
            assertThat(asked).isEmpty();

            assertThat(registry.get(ToolRegistry.class).toolNames()).containsSubsequence("early", "late");
            registry.get(ToolRegistry.class).toolNames();
            assertThat(asked).containsExactly("source");
        }
    }

    /** A tool that holds something until it is closed. */
    private static final class ClosingTool implements ToolProvider, AutoCloseable {

        private final String name;
        private volatile boolean closed;

        ClosingTool() {
            this("closing");
        }

        ClosingTool(String name) {
            this.name = name;
        }

        @Override
        public Set<String> toolNames() { return Set.of(name); }

        @Override
        public Optional<Tool> create(ToolRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class InMemorySettings implements ToolRepository {

        private final Map<String, ToolSettings> settings = new HashMap<>();

        @Override
        public ToolSettings getSettings(String toolName) {
            return settings.getOrDefault(toolName, ToolSettings.none());
        }

        @Override
        public Map<String, ToolSettings> getAllSettings() {
            return Map.copyOf(settings);
        }

        @Override
        public void save(String toolName, ToolSettings toolSettings) {
            settings.put(toolName, toolSettings);
        }

        @Override
        public void delete(String toolName) {
            settings.remove(toolName);
        }

        @Override
        public long getVersion() {
            return 0;
        }
    }
}
