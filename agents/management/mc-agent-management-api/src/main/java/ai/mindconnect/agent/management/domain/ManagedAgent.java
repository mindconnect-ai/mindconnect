package ai.mindconnect.agent.management.domain;

import ai.mindconnect.agent.AgentId;

import java.time.Instant;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.UserId;

/**
 * An agent as it is kept and edited: the definition the runtime runs, and
 * beside it what only a person looking at a list of agents needs.
 *
 * @param id             {@code null} for an agent not stored yet; the
 *                       management gives it one
 * @param definition     what a session and a turn are handed — name,
 *                       instructions, model, tools, and in its metadata what
 *                       the capabilities read
 * @param group          the heading an agent is filed under in lists and
 *                       pickers; empty for none
 * @param icon           the name of the symbol shown with the agent;
 *                       empty to let the surface pick
 * @param welcomeMessage what an empty chat with this agent shows; empty for
 *                       the surface's own greeting
 * @param createdAt      when the management stored it; empty until then
 * @param updatedAt      when it was last changed; empty until it is stored
 * @param version        counts the changes; a change says which version it
 *                       was made from, and is refused when that is not the
 *                       one stored any more
 */
public record ManagedAgent(
        AgentId id,
        AgentDefinition definition,
        Optional<String> group,
        Optional<String> icon,
        Optional<String> welcomeMessage,
        Status status,
        Optional<Instant> createdAt,
        Optional<Instant> updatedAt,
        long version
) {

    /**
     * The definition as a stored agent's: {@link AgentSource#MANAGED} and read from no file, whatever it was
     * handed or read with.
     */
    public ManagedAgent {
        definition = definition == null ? null : definition.withSource(AgentSource.MANAGED).withFile(null);
    }

    /**
     * The name of the seeded agent a chat runs on when nothing names another — a chat opened from no
     * agent page, a Responses API call whose {@code model} names no agent.
     */
    public static final String DEFAULT_CHAT_AGENT = "default-chat";

    /** Whether an agent is in use. Only an {@link #ACTIVE} one is found by name when another agent calls it. */
    public enum Status {
        DRAFT,
        ACTIVE,
        DEPRECATED
    }

    /** A new active agent around a definition, to be handed to {@code AgentManagement.create}. */
    public static ManagedAgent of(AgentDefinition definition) {
        return new ManagedAgent(null, definition, Optional.empty(), Optional.empty(), Optional.empty(),
                Status.ACTIVE, Optional.empty(), Optional.empty(), 0);
    }

    public ManagedAgent withDefinition(AgentDefinition changed) {
        return new ManagedAgent(id, changed, group, icon, welcomeMessage, status, createdAt, updatedAt, version);
    }

    public ManagedAgent withStatus(Status changed) {
        return new ManagedAgent(id, definition, group, icon, welcomeMessage, changed, createdAt, updatedAt, version);
    }

    /** How the agent is shown: its group, its symbol and what an empty chat with it says; empty for none. */
    public ManagedAgent shownAs(Optional<String> group, Optional<String> icon, Optional<String> welcomeMessage) {
        return new ManagedAgent(id, definition, group, icon, welcomeMessage, status, createdAt, updatedAt, version);
    }

    /**
     * The spec of {@code user}'s session on this agent, to be made further with the spec's own methods
     * and opened with {@code SessionManagement.createSession}: it runs on this definition, and its
     * metadata names the agent ({@link ManagedSession#AGENT_ID}) as where the session's definition came
     * from, so the session can tell later whether the agent changed.
     */
    public SessionSpec sessionSpec(UserId user) {
        return SessionSpec.of(user, definition).withMetadata(ManagedSession.AGENT_ID, id.value());
    }
}
