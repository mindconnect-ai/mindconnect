package ai.mindconnect.agent.tools.usermemory;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;

/**
 * What agents remember about the scope's user, as a client reaches it through the runtime: each method is the
 * {@link UserMemoryService}'s of the same kind for the user of the scope, so another user's entries do not exist
 * here. An {@code agentId} names an agent's own memory; {@code null} the memory every agent of the user shares.
 *
 * <p>Every method throws {@link IllegalStateException} if the scope has no user.
 */
public interface OwnMemoryService {

    /** As {@link UserMemoryService#list(ai.mindconnect.agent.UserId)}: every entry, most recently changed first. */
    List<MemoryEntry> getEntries();

    /** As {@link UserMemoryService#read(ai.mindconnect.agent.UserId, AgentId, String)}. */
    Optional<MemoryEntry> findEntry(AgentId agentId, String name);

    /**
     * As {@link UserMemoryService#delete(ai.mindconnect.agent.UserId, AgentId, String)}.
     *
     * @return false when there was nothing of that name
     */
    boolean delete(AgentId agentId, String name);
}
