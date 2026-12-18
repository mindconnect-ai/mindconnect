package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OverlayToolRegistryTest {

    private static final ToolCallScope SCOPE = ToolCallScope.detached(UserId.of("alice"));

    @Test
    void without_settings_everything_passes_through_untouched() {
        OverlayToolRegistry registry = overlay(new FakeRepository());

        assertThat(registry.toolNames()).containsExactly("glob", "web_search");
        Tool tool = registry.resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE)).orElseThrow();
        assertThat(tool.definition().description()).isEqualTo("description of glob");
    }

    @Test
    void a_disabled_tool_leaves_the_catalog_and_stops_resolving() {
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(false, null, Map.of(), null));
        OverlayToolRegistry registry = overlay(repository);

        assertThat(registry.toolNames()).containsExactly("web_search");
        assertThat(registry.toolNamesByGroup()).doesNotContainKey("files");
        assertThat(registry.resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE))).isEmpty();
    }

    @Test
    void an_agent_cannot_bring_a_disabled_tool_back() {
        // The operator's switch is policy, not a suggestion.
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(false, null, Map.of(), null));
        ToolBinding bound = ToolBinding.of("glob").withDescription("I really want this one");

        assertThat(overlay(repository).resolve(ToolRequest.of(bound).withCaller(SCOPE))).isEmpty();
    }

    @Test
    void an_operators_description_replaces_the_sources() {
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(null, "Finds files. Pass a project directory.", Map.of(), null));

        Tool tool = overlay(repository).resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE)).orElseThrow();

        assertThat(tool.definition().description()).isEqualTo("Finds files. Pass a project directory.");
        assertThat(tool.definition().name()).isEqualTo("glob");
    }

    @Test
    void an_agents_own_description_wins_over_the_operators() {
        // Text inherits downwards: whoever builds the agent is more specific.
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(null, "operator text", Map.of(), null));

        Tool tool = overlay(repository).resolve(ToolRequest.of(ToolBinding.of("glob").withDescription("agent text")).withCaller(SCOPE)).orElseThrow();

        assertThat(tool.definition().description()).isEqualTo("agent text");
    }

    @Test
    void the_operators_text_applies_where_the_agent_stays_silent() {
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(null, "operator text", Map.of(), null));

        Tool tool = overlay(repository).resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE)).orElseThrow();

        assertThat(tool.definition().description()).isEqualTo("operator text");
    }

    @Test
    @SuppressWarnings("unchecked")
    void parameter_descriptions_are_replaced_one_by_one() {
        FakeRepository repository = new FakeRepository().set("glob",
                new ToolSettings(null, null, Map.of("pattern", "Glob syntax: **/*.java"), null));

        Tool tool = overlay(repository).resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE)).orElseThrow();

        Map<String, Object> properties = (Map<String, Object>) tool.definition().parametersSchema().get("properties");
        assertThat((Map<String, Object>) properties.get("pattern"))
                .containsEntry("description", "Glob syntax: **/*.java")
                .containsEntry("type", "string");                 // structure untouched
        assertThat((Map<String, Object>) properties.get("path"))
                .containsEntry("description", "where to look");   // not mentioned, so unchanged
        assertThat(tool.definition().parametersSchema()).containsEntry("required", List.of("path", "pattern"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void an_agents_description_does_not_take_the_parameter_texts_with_it() {
        // The agent's description wins over the operator's — but that settles
        // the tool's text, not what its `pattern` field says.
        FakeRepository repository = new FakeRepository().set("glob",
                new ToolSettings(null, "operator text", Map.of("pattern", "Glob syntax: **/*.java"), null));

        Tool tool = overlay(repository).resolve(ToolRequest.of(ToolBinding.of("glob").withDescription("agent text")).withCaller(SCOPE)).orElseThrow();

        assertThat(tool.definition().description()).isEqualTo("agent text");
        Map<String, Object> properties = (Map<String, Object>) tool.definition().parametersSchema().get("properties");
        assertThat((Map<String, Object>) properties.get("pattern"))
                .containsEntry("description", "Glob syntax: **/*.java");
    }

    @Test
    void the_source_is_reachable_beneath_the_decisions() {
        // What the admin UI compares an override against, and where the row
        // of a switched-off tool still comes from.
        FakeRepository repository = new FakeRepository()
                .set("glob", new ToolSettings(false, "operator text", Map.of(), null));
        OverlayToolRegistry registry = overlay(repository);

        ToolRegistry source = registry.source();

        assertThat(registry.toolNames()).doesNotContain("glob");
        assertThat(source.toolNames()).contains("glob");
        assertThat(source.resolve(ToolRequest.of(ToolBinding.of("glob")).withCaller(SCOPE)).orElseThrow().definition().description())
                .isEqualTo("description of glob");
    }

    @Test
    void a_settings_change_is_noticed_without_a_restart() {
        FakeRepository repository = new FakeRepository();
        OverlayToolRegistry registry = overlay(repository);
        assertThat(registry.toolNames()).contains("glob");

        repository.set("glob", new ToolSettings(false, null, Map.of(), null));

        assertThat(registry.toolNames()).doesNotContain("glob");
    }

    @Test
    void an_unchanged_repository_is_read_once() {
        FakeRepository repository = new FakeRepository();
        OverlayToolRegistry registry = overlay(repository);
        registry.toolNames();
        int afterFirst = repository.reads;

        registry.toolNames();
        registry.toolNames();

        assertThat(repository.reads).isEqualTo(afterFirst);
    }

    @Test
    void releasing_a_session_reaches_the_registry_beneath() {
        // The switch decides what may be resolved, not what a session holds:
        // a tool switched off after a call still has its connection to let go.
        FakeRegistry source = new FakeRegistry();
        OverlayToolRegistry registry = new OverlayToolRegistry(source,
                new FakeRepository().set("glob", new ToolSettings(false, null, Map.of(), null)));
        SessionId session = SessionId.random();

        registry.releaseSession(session);

        assertThat(source.released).containsExactly(session);
    }

    private static OverlayToolRegistry overlay(ToolRepository repository) {
        return new OverlayToolRegistry(new FakeRegistry(), repository);
    }

    /** Two tools, one per group, with a small schema. */
    private static final class FakeRegistry implements ToolRegistry {

        final List<SessionId> released = new java.util.ArrayList<>();

        @Override
        public void releaseSession(SessionId sessionId) {
            released.add(sessionId);
        }

        @Override
        public Optional<Tool> resolve(ToolRequest request) {
            ToolBinding binding = request.binding();
            String name = binding.toolName();
            if (!name.equals("glob") && !name.equals("web_search")) {
                return Optional.empty();
            }
            Tool tool = new Tool() {

                private Map<String, Object> parametersSchema() {
                    Map<String, Object> properties = new LinkedHashMap<>();
                    properties.put("path", new LinkedHashMap<>(Map.of(
                            "type", "string", "description", "where to look")));
                    properties.put("pattern", new LinkedHashMap<>(Map.of(
                            "type", "string", "description", "what to match")));
                    Map<String, Object> schema = new LinkedHashMap<>();
                    schema.put("type", "object");
                    schema.put("properties", properties);
                    schema.put("required", List.of("path", "pattern"));
                    return schema;
                }
                @Override public ToolDefinition definition() {
                    return new ToolDefinition(name, "description of " + name, parametersSchema());
                }

                @Override public ToolOutput execute(ToolCall call) {
                    return ToolOutput.ok(execute(call.arguments()));
                }

                public String execute(Map<String, Object> arguments) { return "ran " + name; }
            };
            // The same chain the real registry applies, so the agent-level
            // description is in play here exactly as it is in production.
            return Optional.of(BoundToolResolver.bind(binding, tool));
        }

        @Override public Set<String> toolNames() {
            return new LinkedHashSet<>(List.of("glob", "web_search"));
        }

        @Override public Map<String, Set<String>> toolNamesByGroup() {
            Map<String, Set<String>> byGroup = new LinkedHashMap<>();
            byGroup.put("files", Set.of("glob"));
            byGroup.put("web", Set.of("web_search"));
            return byGroup;
        }
    }

    /** Settings in memory, counting how often they were read. */
    private static final class FakeRepository implements ToolRepository {

        private final Map<String, ToolSettings> settings = new LinkedHashMap<>();
        private long version;
        int reads;

        FakeRepository set(String toolName, ToolSettings value) {
            settings.put(toolName, value);
            version++;
            return this;
        }

        @Override public ToolSettings getSettings(String toolName) {
            return settings.getOrDefault(toolName, ToolSettings.none());
        }

        @Override public Map<String, ToolSettings> getAllSettings() {
            reads++;
            return Map.copyOf(settings);
        }

        @Override public void save(String toolName, ToolSettings value) {
            set(toolName, value);
        }

        @Override public void delete(String toolName) {
            settings.remove(toolName);
            version++;
        }

        @Override public long getVersion() { return version; }
    }
}
