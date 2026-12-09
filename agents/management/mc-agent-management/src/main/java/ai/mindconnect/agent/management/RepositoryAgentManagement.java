package ai.mindconnect.agent.management;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * Agent management on a repository: the repository keeps, this class holds
 * what makes a set of agents usable — ids nobody chooses, names that are
 * unique, and a change that knows which version it was made from.
 */
public final class RepositoryAgentManagement implements AgentManagement {

    private final AgentRepository agentRepository;

    public RepositoryAgentManagement(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
    }

    @Override
    public List<ManagedAgent> getAgents() {
        return agentRepository.findAll().stream()
                .sorted(Comparator.comparing(agent -> agent.definition().name()))
                .toList();
    }

    @Override
    public Optional<ManagedAgent> findAgent(AgentId id) {
        return agentRepository.find(id);
    }

    @Override
    public Optional<ManagedAgent> findByName(String name) {
        return agentRepository.findAll().stream().filter(agent -> agent.definition().name().equals(name)).findFirst();
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        // An agent that comes with an id — from a file — keeps it: what refers to it elsewhere still does.
        AgentId id = agent.id() != null ? agent.id() : AgentId.of(UUID.randomUUID().toString());
        requireFreeName(agent.definition().name(), id);
        Optional<Instant> now = Optional.of(Instant.now());
        return agentRepository.create(new ManagedAgent(id, identified(agent.definition(), id), agent.group(),
                agent.icon(), agent.welcomeMessage(), agent.status(), now, now, 1));
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return agentRepository.update(id, stored -> {
            if (stored.version() != expectedVersion) {
                throw new StaleVersionException("Agent", stored.definition().name(), expectedVersion,
                        stored.version());
            }
            ManagedAgent changed = change.apply(stored);
            requireFreeName(changed.definition().name(), id);
            // The identity, the time of creation and the count of changes are not the caller's to set.
            return new ManagedAgent(id, identified(changed.definition(), id), changed.group(),
                    changed.icon(), changed.welcomeMessage(), changed.status(), stored.createdAt(),
                    Optional.of(Instant.now()), stored.version() + 1);
        }).orElseThrow(() -> new IllegalArgumentException("There is no agent " + id.value()));
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        ManagedAgent original = agentRepository.find(id).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + id.value()));
        AgentDefinition definition = original.definition();
        return create(new ManagedAgent(null, AgentDefinition.builder()
                .name(freeNameLike(definition.name()))
                .description(definition.description())
                .instructions(definition.instructions())
                .modelSettings(definition.modelSettings())
                .toolBindings(definition.tools())
                .maxRounds(definition.maxRounds())
                .metadata(definition.metadata())
                .build(),
                original.group(), original.icon(), original.welcomeMessage(), original.status(), Optional.empty(),
                Optional.empty(), 0));
    }

    @Override
    public void delete(AgentId id) {
        agentRepository.delete(id);
    }

    /** The earlier form of the whole agent, dropped on write. */
    private static final String EARLIER_COPY = "earlier.definition";

    /** The definition saying whose it is: the tools it binds read there which agent calls them. */
    private static AgentDefinition identified(AgentDefinition definition, AgentId id) {
        if (id.value().equals(definition.metadata().get(AgentDefinition.AGENT_ID))
                && !definition.metadata().containsKey(EARLIER_COPY)) {
            return definition;
        }
        return definition.toBuilder().metadata(AgentDefinition.AGENT_ID, id.value()).metadata(EARLIER_COPY, null)
                .build();
    }

    private void requireFreeName(String name, AgentId owner) {
        findByName(name).filter(taken -> !taken.id().equals(owner)).ifPresent(taken -> {
            throw new IllegalArgumentException("There is an agent named " + name + " already");
        });
    }

    /** {@code name-copy}, or with the first number that makes it free. */
    private String freeNameLike(String name) {
        String candidate = name + "-copy";
        for (int number = 2; findByName(candidate).isPresent(); number++) {
            candidate = name + "-copy-" + number;
        }
        return candidate;
    }
}
