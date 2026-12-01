package ai.mindconnect.agent.protocol;

import java.time.Instant;

/**
 * The binding of a conversation ({@link Conversation}) to a named agent, so every
 * {@link Response} request is just {@code sessionId + input}: unlike OpenAI, model,
 * instructions and tools are server-side configuration. The runtime state of a
 * session is not part of the protocol.
 */
public record Session(
        String id,
        String conversationId,
        String agentName,
        Instant createdAt
) {}
