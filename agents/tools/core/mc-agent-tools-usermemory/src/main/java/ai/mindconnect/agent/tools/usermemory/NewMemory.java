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
 *         .forAgent(agentId).content("Leads purchasing.").sourceSessionId(sessionId).build());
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

    /** Starts a memory of the user's own; everything else is optional. */
    public static Builder of(UserId userId, String name, MemoryType type, String description) {
        return new Builder(userId, name, type, description);
    }

    /** Collects the optional values of a {@link NewMemory}. */
    public static final class Builder {

        private final UserId userId;
        private final String name;
        private final MemoryType type;
        private final String description;
        private AgentId agentId;
        private String content;
        private SessionId sourceSessionId;

        private Builder(UserId userId, String name, MemoryType type, String description) {
            this.userId = userId;
            this.name = name;
            this.type = type;
            this.description = description;
        }

        /** In the memory {@code agentId} keeps; null, the default, for the user's own. */
        public Builder forAgent(AgentId agentId) {
            this.agentId = agentId;
            return this;
        }

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder sourceSessionId(SessionId sourceSessionId) {
            this.sourceSessionId = sourceSessionId;
            return this;
        }

        public NewMemory build() {
            return new NewMemory(userId, agentId, name, type, description, content, sourceSessionId);
        }
    }
}
