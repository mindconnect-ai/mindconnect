package ai.mindconnect.agent.management;

import java.time.Instant;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * Agent management on a repository: the repository keeps, this class holds
 * what makes a set of agents usable — ids nobody chooses, names that are
 * unique, and a change that knows which version it was made from.
 */
public final class RepositoryAgentManagement implements AgentManagement {

    private final AgentRepository agents;

    public RepositoryAgentManagement(AgentRepository agents) {
        this.agents = agents;
    }

    @Override
    public List<ManagedAgent> list() {
        return agents.findAll().stream()
                .sorted(Comparator.comparing(agent -> agent.definition().name()))
                .toList();
    }

    @Override
    public Optional<ManagedAgent> find(AgentId id) {
        return agents.find(id);
    }

    @Override
    public Optional<ManagedAgent> findByName(String name) {
        return agents.findAll().stream().filter(agent -> agent.definition().name().equals(name)).findFirst();
    }

    @Override
    public ManagedAgent create(ManagedAgent agent) {
        // An agent that comes with an id — from a file — keeps it: what refers to it elsewhere still does.
        AgentId id = agent.id() != null ? agent.id() : AgentId.of(UUID.randomUUID().toString());
        requireFreeName(agent.definition().name(), id);
        Instant now = Instant.now();
        return agents.create(new ManagedAgent(id, identified(agent.definition(), id), agent.group(), agent.icon(),
                agent.welcomeMessage(), agent.status(), now, now, 1));
    }

    @Override
    public ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change) {
        return agents.update(id, stored -> {
            if (stored.version() != expectedVersion) {
                throw new ConcurrentModificationException("Agent " + stored.definition().name()
                        + " was changed since version " + expectedVersion);
            }
            ManagedAgent changed = change.apply(stored);
            requireFreeName(changed.definition().name(), id);
            // The identity, the time of creation and the count of changes are not the caller's to set.
            return new ManagedAgent(id, identified(changed.definition(), id), changed.group(), changed.icon(),
                    changed.welcomeMessage(), changed.status(), stored.createdAt(), Instant.now(),
                    stored.version() + 1);
        }).orElseThrow(() -> new IllegalArgumentException("There is no agent " + id.value()));
    }

    @Override
    public ManagedAgent copy(AgentId id) {
        ManagedAgent original = agents.find(id).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + id.value()));
        AgentDefinition definition = original.definition();
        return create(new ManagedAgent(null, new AgentDefinition(freeNameLike(definition.name()),
                definition.description(), definition.instructions(), definition.modelSettings(),
                definition.tools(), definition.maxRounds(), definition.metadata()),
                original.group(), original.icon(), original.welcomeMessage(), original.status(), null, null, 0));
    }

    @Override
    public void delete(AgentId id) {
        agents.delete(id);
    }

    /** What agents written before 1.0 carry in their definition: the whole agent once more, in its earlier form. */
    private static final String EARLIER_COPY = "earlier.definition";

    /** The definition saying whose it is: the tools it binds read there which agent calls them. */
    private static AgentDefinition identified(AgentDefinition definition, AgentId id) {
        if (id.value().equals(definition.metadata().get(AgentDefinition.AGENT_ID))
                && !definition.metadata().containsKey(EARLIER_COPY)) {
            return definition;
        }
        Map<String, Object> metadata = new HashMap<>(definition.metadata());
        metadata.put(AgentDefinition.AGENT_ID, id.value());
        metadata.remove(EARLIER_COPY);
        return new AgentDefinition(definition.name(), definition.description(), definition.instructions(),
                definition.modelSettings(), definition.tools(), definition.maxRounds(), metadata);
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
