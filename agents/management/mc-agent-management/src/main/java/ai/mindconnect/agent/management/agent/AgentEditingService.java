package ai.mindconnect.agent.management.agent;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;

/**
 * Creating, changing and showing agents the way a person edits them, whatever the client: the rules every
 * edited agent keeps, over the runtime's {@link AgentManagement}, which asks the access policy. An installer
 * or a seed stores through the agent management itself.
 *
 * <p>A missing agent is {@link DomainException} NOT_FOUND, a name another agent has NAME_TAKEN, an agent no
 * session could run with INVALID; a version that is no longer the stored one is a
 * {@link ai.mindconnect.common.StaleVersionException}. What the store owns is not the caller's: the id, the
 * times, the version, and the agent's id in its definition's metadata ({@link AgentDefinition#AGENT_ID}),
 * which an agent is shown without.
 */
public interface AgentEditingService {

    /** Every agent the caller may read, by name. */
    List<ManagedAgent> getAgents();

    /** @throws DomainException NOT_FOUND for an agent that does not exist or the caller may not read */
    ManagedAgent getAgent(AgentId id);

    /** The LLM config a new agent runs on when it names none; empty where the installation has no default model. */
    Optional<String> findDefaultModel();

    /** A new agent; whatever it says of its id, times and version is the store's to set. Active unless it says otherwise. */
    ManagedAgent create(ManagedAgent agent);

    /** The agent as {@code change} makes it of the stored one, refused if it is no longer {@code expectedVersion}. */
    ManagedAgent update(AgentId id, long expectedVersion, UnaryOperator<ManagedAgent> change);

    /** The agent as {@code change} makes it of the one stored now, whatever its version. */
    ManagedAgent update(AgentId id, UnaryOperator<ManagedAgent> change);

    /** The agent as stored with its tools as {@code change} makes them of the tools it has, each with its id. */
    ManagedAgent updateTools(AgentId id, UnaryOperator<List<ToolBinding>> change);

    /** A new agent like this one, under a name that is free. */
    ManagedAgent copy(AgentId id);

    /** @throws DomainException NOT_FOUND for an agent that does not exist or the caller may not read */
    void delete(AgentId id);
}
