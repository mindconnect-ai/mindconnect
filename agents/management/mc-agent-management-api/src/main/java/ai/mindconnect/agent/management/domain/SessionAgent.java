package ai.mindconnect.agent.management.domain;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * The agent a session runs on: the definition it took when it began, kept in the session and changed
 * only there, and how that stands against the stored agent it was taken from
 * ({@link ManagedSession#agentId()}). What is resolved by name at each turn — tools, permission rules,
 * the model's config, skills, MCP servers — is not part of it and stays the installation's as it is now.
 *
 * @param definition       what every turn of the session runs on
 * @param changedInSession whether the session's copy differs from what it began with: a model, a prompt,
 *                         tools or sub-agents changed in the session
 * @param outdated         empty while the stored agent is as it was when the session took it, and for a
 *                         session taken from no stored agent
 */
public record SessionAgent(AgentDefinition definition, boolean changedInSession, Optional<Outdated> outdated) {

    /** Why the stored agent no longer is what the session began with. */
    public enum Outdated {
        /** The agent was edited since: a new session on it would run on another definition. */
        AGENT_CHANGED,
        /** The agent is gone: the session keeps running on its copy. */
        AGENT_DELETED
    }
}
