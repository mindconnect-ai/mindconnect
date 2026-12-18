package ai.mindconnect.agent.management.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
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
    public Optional<ManagedAgent> findAgentById(AgentId id) {
        return agentRepository.findById(id);
    }

    @Override
    public Optional<ManagedAgent> findAgentByName(String name) {
        return agentRepository.findByName(name);
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        // An agent that comes with an id — from a file — keeps it: what refers to it elsewhere still does.
        AgentId id = agent.id() != null ? agent.id() : AgentId.of(UUID.randomUUID().toString());
        requireFreeName(agent.definition().name(), id);
        Optional<Instant> now = Optional.of(Instant.now());
        return agentRepository.insert(new ManagedAgent(id, identified(agent.definition(), id), agent.group(),
                agent.icon(), agent.welcomeMessage(), agent.status(), now, now, 1));
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return update(id, (Long) expectedVersion, change);
    }

    @Override
    public ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change) {
        return update(id, null, change);
    }

    /** @param expectedVersion {@code null} changes the agent as stored, whatever its version */
    private ManagedAgent update(AgentId id, Long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return agentRepository.update(id, stored -> {
            if (expectedVersion != null && stored.version() != expectedVersion) {
                throw new StaleVersionException("Agent", stored.definition().name(), expectedVersion,
                        stored.version());
            }
            ManagedAgent changed = change.apply(stored);
            requireFreeName(changed.definition().name(), id);
            // The identity, the time of creation and the count of changes are not the caller's to set.
            return new ManagedAgent(id, identified(changed.definition(), id), changed.group(),
                    changed.icon(), changed.welcomeMessage(), changed.status(), stored.createdAt(),
                    Optional.of(Instant.now()), stored.version() + 1);
        }).orElseThrow(() -> NotFoundException.of("Agent", id.value()));
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        ManagedAgent original = agentRepository.findById(id).orElseThrow(() ->
                NotFoundException.of("Agent", id.value()));
        AgentDefinition definition = original.definition();
        return create(new ManagedAgent(null, definition.withName(freeNameLike(definition.name())),
                original.group(), original.icon(), original.welcomeMessage(), original.status(), Optional.empty(),
                Optional.empty(), 0));
    }

    @Override
    public void delete(AgentId id) {
        if (!agentRepository.deleteById(id)) {
            throw NotFoundException.of("Agent", id.value());
        }
    }

    /** The earlier form of the whole agent, dropped on write. */
    private static final String EARLIER_COPY = "earlier.definition";

    /** The definition saying whose it is: the tools it binds read there which agent calls them. */
    private static AgentDefinition identified(AgentDefinition definition, AgentId id) {
        if (id.value().equals(definition.metadata().get(AgentDefinition.AGENT_ID))
                && !definition.metadata().containsKey(EARLIER_COPY)) {
            return definition;
        }
        return definition.withMetadata(AgentDefinition.AGENT_ID, id.value()).withMetadata(EARLIER_COPY, null);
    }

    private void requireFreeName(String name, AgentId owner) {
        findAgentByName(name).filter(taken -> !taken.id().equals(owner)).ifPresent(taken -> {
            // The name the caller chose, nothing of the agent that has it: it may be one the caller cannot read.
            throw DomainException.nameTaken("Agent", name);
        });
    }

    /** {@code name-copy}, or with the first number that makes it free. */
    private String freeNameLike(String name) {
        String candidate = name + "-copy";
        for (int number = 2; findAgentByName(candidate).isPresent(); number++) {
            candidate = name + "-copy-" + number;
        }
        return candidate;
    }
}
