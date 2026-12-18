package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;

/** For whom and in which turn a hook runs. */
public record AgentContext(Session session, AgentDefinition agent, TurnId turnId) { }
