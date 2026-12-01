package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.session.domain.Session;

/**
 * Where a session's agents come from: the files in the session's working
 * directory and the user's home, a server's agent repository per tenant, a
 * list in code. Contributed; bound to the session where it is asked, it is the
 * same {@link AgentResolver} a bare loop reads its agents from.
 */
@FunctionalInterface
public interface SessionAgentResolver {

    AgentResolver forSession(Session session);

    /** Several as one, the one named first winning a name. */
    static SessionAgentResolver combined(SessionAgentResolver... resolvers) {
        return combined(List.of(resolvers));
    }

    /** As {@link #combined(SessionAgentResolver...)}, for resolvers gathered at run time. */
    static SessionAgentResolver combined(List<SessionAgentResolver> resolvers) {
        List<SessionAgentResolver> fixed = List.copyOf(resolvers);
        return combinedEachTime(() -> fixed);
    }

    /**
     * Several as one, the first contribution in order ({@code Ordered}, else as installed) winning a name; the list is read anew
     * each time it is asked, because resolvers are contributed and the list is not complete until
     * every plugin is installed.
     */
    static SessionAgentResolver combinedEachTime(Supplier<List<SessionAgentResolver>> resolvers) {
        return session -> AgentResolver.combined(resolvers.get().stream()
                .map(each -> each.forSession(session))
                .toList());
    }

    /** Agents that are the same in every session. */
    static SessionAgentResolver of(AgentResolver agentResolver) {
        return session -> agentResolver;
    }
}
