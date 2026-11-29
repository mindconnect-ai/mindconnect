package ai.mindconnect.agent.session.api.domain;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

/** For whom and in which turn a hook runs. */
public record AgentContext(Session session, AgentDefinition agent, TurnId turnId) { }
