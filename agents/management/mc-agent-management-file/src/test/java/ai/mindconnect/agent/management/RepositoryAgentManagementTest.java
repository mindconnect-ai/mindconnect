package ai.mindconnect.agent.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;


import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** The same management over both kinds of repository. */
class RepositoryAgentManagementTest {

    private static final ScopeSupplier NAMESPACES = ScopeSupplier.fixed(new Namespace("test"));

    @TempDir
    static Path directory;

    /** A fresh repository of each kind per test: the file one in a folder of its own. */
    static Stream<AgentRepository> repositories() {
        return Stream.of(
                new InMemoryAgentRepository(NAMESPACES),
                new FileAgentRepository(directory.resolve(String.valueOf(System.nanoTime())),
                        new JsonMapperFactory(List.of()).create().registerModule(new JavaTimeModule()), NAMESPACES));
    }

    private static AgentDefinition definition(String name) {
        return AgentDefinition.builder()
                .name(name)
                .description("Looks things up.")
                .instructions("You research.")
                .model("small")
                .toolBindings(List.of(new ToolBinding("web_search", false, Map.of("needsApproval", true))))
                .maxRounds(6)
                .metadata("subAgents", List.of("fact-checker"))
                .build();
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void a_new_agent_is_given_its_id_and_comes_back_as_it_was_stored(AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);

        ManagedAgent created = agents.create(
                ManagedAgent.of(definition("researcher")).shownAs(Optional.of("assistants"), Optional.of("telescope"),
                        Optional.of("What shall I look up?")));

        assertThat(created.id()).isNotNull();
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.createdAt()).isPresent();
        assertThat(agents.findAgent(created.id())).contains(created);
        assertThat(agents.findByName("researcher")).contains(created);
        assertThat(created.definition()).as("as given, and saying whose it is")
                .isEqualTo(identified(definition("researcher"), created.id()));
        assertThatThrownBy(() -> agents.create(ManagedAgent.of(definition("researcher"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void a_change_made_from_the_stored_version_counts_and_one_made_from_an_older_is_refused(
            AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);
        ManagedAgent created = agents.create(ManagedAgent.of(definition("researcher")));
        agents.create(ManagedAgent.of(definition("writer")));

        ManagedAgent renamed = agents.update(created.id(), 1, agent -> agent.withDefinition(definition("scout")));

        assertThat(renamed.id()).isEqualTo(created.id());
        assertThat(renamed.version()).isEqualTo(2);
        assertThat(renamed.createdAt()).isEqualTo(created.createdAt());
        assertThat(agents.findByName("researcher")).isEmpty();
        assertThatThrownBy(() -> agents.update(created.id(), 1, agent -> agent))
                .isInstanceOf(StaleVersionException.class);
        assertThatThrownBy(() -> agents.update(created.id(), 2, agent -> agent.withDefinition(definition("writer"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(agents.findAgent(created.id()).orElseThrow().version()).isEqualTo(2);
        assertThatThrownBy(() -> agents.update(AgentId.of("unknown"), 1, agent -> agent))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void agents_are_listed_by_name_copied_under_a_free_name_and_deleted(AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);
        ManagedAgent writer = agents.create(ManagedAgent.of(definition("writer")));
        agents.create(ManagedAgent.of(definition("researcher")));

        ManagedAgent first = agents.copy(writer.id());
        ManagedAgent second = agents.copy(writer.id());

        assertThat(first.definition().name()).isEqualTo("writer-copy");
        assertThat(second.definition().name()).isEqualTo("writer-copy-2");
        assertThat(first.id()).isNotEqualTo(writer.id());
        assertThat(agents.getAgents()).extracting(agent -> agent.definition().name())
                .containsExactly("researcher", "writer", "writer-copy", "writer-copy-2");

        agents.delete(writer.id());
        agents.delete(AgentId.of("never-there"));

        assertThat(agents.findAgent(writer.id())).isEmpty();
        assertThat(agents.getAgents()).hasSize(3);
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void the_runtime_finds_an_active_agent_by_name_and_no_other(AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);
        agents.create(ManagedAgent.of(definition("researcher")));
        agents.create(ManagedAgent.of(definition("draft")).withStatus(ManagedAgent.Status.DRAFT));
        ManagedAgentResolver resolver = new ManagedAgentResolver(agents);

        assertThat(resolver.resolve("researcher"))
                .contains(identified(definition("researcher"), agents.findByName("researcher").orElseThrow().id()));
        assertThat(resolver.resolve("draft")).isEmpty();
        assertThat(resolver.resolve("nobody")).isEmpty();
        assertThat(resolver.all()).extracting(AgentDefinition::name).containsExactly("researcher");
    }

    @org.junit.jupiter.api.Test
    void an_agent_file_that_is_no_agent_any_more_is_left_out_and_the_others_are_listed() throws Exception {
        Path base = directory.resolve(String.valueOf(System.nanoTime()));
        AgentManagement agents = new RepositoryAgentManagement(new FileAgentRepository(base,
                new JsonMapperFactory(List.of()).create().registerModule(new JavaTimeModule()), NAMESPACES));
        ManagedAgent kept = agents.create(ManagedAgent.of(definition("researcher")));
        Path stored = base.resolve("test").resolve("managed-agents").resolve(kept.id().value() + ".json");
        // An agent stored before every agent had to name its model.
        java.nio.file.Files.writeString(stored.resolveSibling("without-model.json"),
                java.nio.file.Files.readString(stored).replaceAll("\"model\"\\s*:\\s*\"small\"", "\"model\" : null"));

        assertThat(agents.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("researcher");
    }

    /** The definition as it is stored: with its agent's id in its metadata. */
    private static AgentDefinition identified(AgentDefinition definition, AgentId id) {
        Map<String, Object> metadata = new java.util.HashMap<>(definition.metadata());
        metadata.put(AgentDefinition.AGENT_ID, id.value());
        return AgentDefinition.builder()
                .name(definition.name())
                .description(definition.description())
                .instructions(definition.instructions())
                .modelSettings(definition.modelSettings())
                .toolBindings(definition.tools())
                .maxRounds(definition.maxRounds())
                .metadata(metadata)
                .build();
    }
}
