package ai.mindconnect.agent.tools.usermemory;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

/**
 * What {@link UserMemoryService#write} is asked to keep. Not stored as it is:
 * the service checks and normalises it into a {@link MemoryEntry}.
 *
 * <pre>{@code
 * memory.write(NewMemory.of(user, "role", MemoryType.USER, "Head of purchasing")
 *         .withAgentId(agentId).withContent("Leads purchasing.").withSourceSessionId(sessionId));
 * }</pre>
 *
 * @param userId          whose memory it is
 * @param agentId         the agent whose memory it goes into, or null for the user's own
 * @param name            the name, normalised by the service
 * @param type            what kind of memory it is
 * @param description     one line saying what it is
 * @param content         the memory itself; null or blank takes the description
 * @param sourceSessionId the chat it came from, or null
 */
public record NewMemory(UserId userId, AgentId agentId, String name, MemoryType type, String description,
                        String content, SessionId sourceSessionId) {

    /** A memory of the user's own, without content or source; the description stands in for the content. */
    public static NewMemory of(UserId userId, String name, MemoryType type, String description) {
        return new NewMemory(userId, null, name, type, description, null, null);
    }

    /** In the memory {@code agentId} keeps; {@code null} for the user's own. */
    public NewMemory withAgentId(AgentId agentId) {
        return new NewMemory(userId, agentId, name, type, description, content, sourceSessionId);
    }

    /** The memory itself; {@code null} or blank takes the description. */
    public NewMemory withContent(String content) {
        return new NewMemory(userId, agentId, name, type, description, content, sourceSessionId);
    }

    /** The chat it came from; {@code null} for none. */
    public NewMemory withSourceSessionId(SessionId sourceSessionId) {
        return new NewMemory(userId, agentId, name, type, description, content, sourceSessionId);
    }
}
