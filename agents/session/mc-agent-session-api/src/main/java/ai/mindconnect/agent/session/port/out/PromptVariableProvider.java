package ai.mindconnect.agent.session.port.out;

import java.util.Map;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;

/**
 * Contributes values instructions may refer to: the date, the user, the working directory. Asked in
 * the providers' order ({@code Ordered}, else as installed); of two that set one name, the later wins.
 */
public interface PromptVariableProvider {

    Map<String, Object> variables(AgentDefinition agent, Session session);
}
