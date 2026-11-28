package ai.mindconnect.agent.runtime.capabilities.subagent;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.runtime.api.domain.Session;

/**
 * Where a session's agents come from: the files in the session's working
 * directory and the user's home, a server's agent repository per tenant, a
 * list in code. Contributed; bound to the session where it is asked, it is the
 * same {@link AgentResolver} a bare loop reads its agents from.
 */
@FunctionalInterface
public interface SessionAgentResolver {

    AgentResolver forSession(Session session);

    /**
     * Several as one, the contribution installed first winning a name. Takes a
     * supplier because resolvers are contributed and the list is not complete
     * until every plugin is installed.
     */
    static SessionAgentResolver firstOf(Supplier<List<SessionAgentResolver>> sessionAgentResolver) {
        return session -> AgentResolver.firstOf(sessionAgentResolver.get().stream()
                .map(each -> each.forSession(session))
                .toList());
    }

    /** Agents that are the same in every session. */
    static SessionAgentResolver of(AgentResolver agentResolver) {
        return session -> agentResolver;
    }
}
