package ai.mindconnect.agent.management.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepository;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The same management over both kinds of repository. */
class RepositoryAgentManagementTest {

    private static final ScopeSupplier NAMESPACES = ScopeSupplier.withHome(new Namespace("test"));

    @TempDir
    static Path directory;

    /** A fresh repository of each kind per test: the file one in a folder of its own. */
    static Stream<AgentRepository> repositories() {
        return Stream.of(
                new InMemoryAgentRepository(NAMESPACES),
                new FileAgentRepository(directory.resolve(String.valueOf(System.nanoTime())),
                        new JsonMapperFactory(List.of()).create().registerModule(new JavaTimeModule()), NAMESPACES, AccessFilterSupplier.ALL));
    }

    private static AgentDefinition definition(String name) {
        return AgentDefinition.of(name, "small")
                .withDescription("Looks things up.")
                .withInstructions("You research.")
                .withToolBindings(List.of(new ToolBinding("web_search", false, Map.of("needsApproval", true))))
                .withMaxRounds(6)
                .withMetadata("subAgents", List.of("fact-checker"));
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
        assertThat(agents.findAgentById(created.id())).contains(created);
        assertThat(agents.findAgentByName("researcher")).contains(created);
        assertThat(created.definition()).as("as given, and saying whose it is")
                .isEqualTo(identified(definition("researcher"), created.id()));
        assertThatThrownBy(() -> agents.create(ManagedAgent.of(definition("researcher"))))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NAME_TAKEN"));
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
        assertThat(agents.findAgentByName("researcher")).isEmpty();
        assertThatThrownBy(() -> agents.update(created.id(), 1, agent -> agent))
                .isInstanceOf(StaleVersionException.class);
        assertThatThrownBy(() -> agents.update(created.id(), 2, agent -> agent.withDefinition(definition("writer"))))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NAME_TAKEN"));
        assertThat(agents.findAgentById(created.id()).orElseThrow().version()).isEqualTo(2);
        assertThatThrownBy(() -> agents.update(AgentId.of("unknown"), 1, agent -> agent))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void a_change_without_a_version_is_made_to_the_agent_as_stored(AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);
        ManagedAgent created = agents.create(ManagedAgent.of(definition("researcher")));
        agents.update(created.id(), 1, agent -> agent.withDefinition(agent.definition().withDescription("Looks up.")));

        ManagedAgent renamed = agents.update(created.id(),
                agent -> agent.withDefinition(agent.definition().withName("scout")));

        assertThat(renamed.version()).isEqualTo(3);
        assertThat(renamed.definition().name()).isEqualTo("scout");
        assertThat(renamed.definition().description()).as("the change in between is kept").isEqualTo("Looks up.");
        assertThatThrownBy(() -> agents.update(AgentId.of("unknown"), agent -> agent))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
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
        assertThatThrownBy(() -> agents.delete(AgentId.of("never-there"))).isInstanceOf(NotFoundException.class);

        assertThat(agents.findAgentById(writer.id())).isEmpty();
        assertThat(agents.getAgents()).hasSize(3);
    }

    @ParameterizedTest
    @MethodSource("repositories")
    void the_runtime_finds_an_active_agent_by_name_and_no_other(AgentRepository repository) {
        AgentManagement agents = new RepositoryAgentManagement(repository);
        agents.create(ManagedAgent.of(definition("researcher")));
        agents.create(ManagedAgent.of(definition("draft")).withStatus(ManagedAgent.Status.DRAFT));
        ActiveAgentResolver resolver = new ActiveAgentResolver(agents);

        assertThat(resolver.resolve("researcher"))
                .contains(identified(definition("researcher"), agents.findAgentByName("researcher").orElseThrow().id()));
        assertThat(resolver.resolve("draft")).isEmpty();
        assertThat(resolver.resolve("nobody")).isEmpty();
        assertThat(resolver.all()).extracting(AgentDefinition::name).containsExactly("researcher");
    }

    @org.junit.jupiter.api.Test
    void an_agent_file_that_is_no_agent_any_more_is_left_out_and_the_others_are_listed() throws Exception {
        Path base = directory.resolve(String.valueOf(System.nanoTime()));
        AgentManagement agents = new RepositoryAgentManagement(new FileAgentRepository(base,
                new JsonMapperFactory(List.of()).create().registerModule(new JavaTimeModule()), NAMESPACES, AccessFilterSupplier.ALL));
        ManagedAgent kept = agents.create(ManagedAgent.of(definition("researcher")));
        Path stored = base.resolve("test").resolve("managed-agents").resolve(kept.id().value() + ".json");
        // An agent stored before every agent had to name its model.
        java.nio.file.Files.writeString(stored.resolveSibling("without-model.json"),
                java.nio.file.Files.readString(stored).replaceAll("\"model\"\\s*:\\s*\"small\"", "\"model\" : null"));

        assertThat(agents.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("researcher");
    }

    /** The definition as it is stored: with its agent's id in its metadata, and saying it is a stored agent's. */
    private static AgentDefinition identified(AgentDefinition definition, AgentId id) {
        Map<String, Object> metadata = new java.util.HashMap<>(definition.metadata());
        metadata.put(AgentDefinition.AGENT_ID, id.value());
        return definition.withMetadata(metadata).withSource(AgentSource.MANAGED);
    }

    @org.junit.jupiter.api.Test
    void a_list_on_files_holds_the_agents_the_scope_may_read_by_their_names() {
        AtomicReference<AccessFilter> readable = new AtomicReference<>(AccessFilter.all());
        AgentManagement agents = new RepositoryAgentManagement(new FileAgentRepository(
                directory.resolve(String.valueOf(System.nanoTime())),
                new JsonMapperFactory(List.of()).create().registerModule(new JavaTimeModule()), NAMESPACES,
                (action, type) -> readable.get()));
        agents.create(ManagedAgent.of(definition("researcher")));
        agents.create(ManagedAgent.of(definition("trader")));

        readable.set(AccessFilter.keys(Set.of("trader")));
        assertThat(agents.getAgents()).extracting(agent -> agent.definition().name()).containsExactly("trader");

        readable.set(AccessFilter.ownedBy(ai.mindconnect.agent.UserId.of("ada")));
        assertThat(agents.getAgents()).as("an agent names no owner").isEmpty();
    }
}
