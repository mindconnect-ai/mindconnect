package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Keeps the agents: what a user interface lists, edits and deletes, and
 * where the runtime finds an agent another agent calls by name.
 *
 * <p>Works in the namespace of whoever calls. A name is unique among the
 * agents of a namespace; the id stays when the name changes.
 */
public interface AgentManagement {

    /** Every agent, by name. */
    List<ManagedAgent> getAgents();

    Optional<ManagedAgent> findAgentById(AgentId id);

    Optional<ManagedAgent> findAgentByName(String name);

    /**
     * Stores a new agent. An id the argument brings is kept — an agent read
     * from a file stays the one it was — and one is given here when it brings
     * none. Its times and its version are given here; whatever the argument
     * says of them is ignored.
     *
     * @throws ai.mindconnect.common.DomainException NAME_TAKEN if another agent has the name
     * @throws IllegalStateException if there is an agent of that id already
     */
    ManagedAgent create(ManagedAgent agent);

    /**
     * Changes an agent that is still the version the change was made from.
     *
     * @param expectedVersion the version the caller read
     * @throws ai.mindconnect.common.NotFoundException if there is no such agent; DomainException NAME_TAKEN if the
     *         change gives it a name another agent has
     * @throws ai.mindconnect.common.StaleVersionException if the agent was
     *         changed since: the caller reads it again and decides
     */
    ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change);

    /**
     * Changes the agent as stored now, whatever version that is: read, changed and written as one step,
     * so that no save in between is lost.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such agent; DomainException NAME_TAKEN if the
     *         change gives it a name another agent has
     */
    ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change);

    /**
     * A new agent like this one, under a name that is free.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such agent
     */
    ManagedAgent copy(AgentId id);

    /**
     * Deletes the agent. Sessions that carry its definition keep it.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such agent
     */
    void delete(AgentId id);
}
