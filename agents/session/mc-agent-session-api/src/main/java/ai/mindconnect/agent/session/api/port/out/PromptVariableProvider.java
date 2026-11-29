package ai.mindconnect.agent.session.api.port.out;

import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;

/** Contributes values instructions may refer to: the date, the user, the working directory. */
public interface PromptVariableProvider {

    Map<String, Object> variables(AgentDefinition agent, Session session);
}
