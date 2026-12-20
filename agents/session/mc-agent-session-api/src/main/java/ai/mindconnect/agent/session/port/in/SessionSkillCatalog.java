package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.domain.Session;

/**
 * The skills an agent may load in a session: what the session's sources hold, as far as the agent picks them and
 * the session's user may use them. One answer for the skill tool a model calls and for a client that offers a
 * person the skills to name, so the two never disagree about what is there.
 */
@FunctionalInterface
public interface SessionSkillCatalog {

    /** Read anew each time it is asked, as every {@link SkillResolver}: a skill written meanwhile is there. */
    SkillResolver usableBy(AgentDefinition agent, Session session);
}
