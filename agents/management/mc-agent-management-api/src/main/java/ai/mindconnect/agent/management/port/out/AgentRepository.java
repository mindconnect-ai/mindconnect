package ai.mindconnect.agent.management.port.out;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;

/** Where the agents of a namespace are kept. Rules — a free name, the right version — are the management's. */
public interface AgentRepository {

    /** @throws IllegalStateException if an agent of that id exists already */
    ManagedAgent insert(ManagedAgent agent);

    Optional<ManagedAgent> findById(AgentId id);

    /** The agent of {@code name}, whoever may read it: names are unique in a namespace. */
    Optional<ManagedAgent> findByName(String name);

    List<ManagedAgent> findAll();

    /**
     * Reads, changes and writes as one step. Empty when there is no such
     * agent; what the change throws comes out and nothing is written.
     */
    Optional<ManagedAgent> update(AgentId id, UnaryOperator<ManagedAgent> change);

    /** Whether there was one. */
    boolean deleteById(AgentId id);
}
