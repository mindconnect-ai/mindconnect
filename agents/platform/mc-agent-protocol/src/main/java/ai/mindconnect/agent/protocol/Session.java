package ai.mindconnect.agent.protocol;

import java.time.Instant;

/**
 * The binding of a conversation ({@link Conversation}) to a named agent, so every
 * {@link Response} request is just {@code sessionId + input}: unlike OpenAI, model,
 * instructions and tools are server-side configuration. The runtime state of a
 * session is not part of the protocol.
 *
 * <p>A session keeps the agent's definition as it was when the session began.
 *
 * @param agentOutdated {@code null} while the agent is as the session took it; {@code AGENT_CHANGED} when
 *                      it was edited since, {@code AGENT_DELETED} when it is gone — the session runs on
 *                      its copy either way, and a new session would run on the agent as it is now
 */
public record Session(
        String id,
        String conversationId,
        String agentName,
        Instant createdAt,
        String agentOutdated
) {}
