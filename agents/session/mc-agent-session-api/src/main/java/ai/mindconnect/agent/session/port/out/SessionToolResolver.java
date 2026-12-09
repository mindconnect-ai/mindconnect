package ai.mindconnect.agent.session.port.out;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;

/**
 * Where a session's tools come from: the classpath, a list handed over in
 * code, the tools of a tool plugin. A tool is not told with every call for
 * whom and where it works — it gets agent and session when it is made, and
 * this is where it is made: the turn service binds every resolver to the turn's
 * agent and session once and hands the loop the {@link ToolResolver} it gets.
 *
 * <p>It answers which tools exist, not who sees them: the agent has to name
 * a tool, and the hooks at {@code SessionHook.TOOL_OFFER} may take it away.
 * Several resolvers stand side by side as contributions; the first in their
 * order ({@code Ordered}, the lower first, else as installed) that knows a name
 * wins.
 */
@FunctionalInterface
public interface SessionToolResolver {

    /**
     * The tools for the agent in the session. The agent is asked for because
     * it may set a tool up its own way: see {@code ToolBinding.metadata}.
     */
    ToolResolver forSession(AgentDefinition agent, Session session);

    /** Several resolvers as one: every tool of each, by name the first that knows it. */
    static SessionToolResolver combined(SessionToolResolver... resolvers) {
        return combined(List.of(resolvers));
    }

    /** As {@link #combined(SessionToolResolver...)}, for resolvers gathered at run time. */
    static SessionToolResolver combined(List<SessionToolResolver> resolvers) {
        List<SessionToolResolver> fixed = List.copyOf(resolvers);
        return combinedEachTime(() -> fixed);
    }

    /**
     * Several resolvers as one, read anew each time it is asked: resolvers are contributed, and
     * the list is not complete until every plugin is installed.
     */
    static SessionToolResolver combinedEachTime(Supplier<List<SessionToolResolver>> resolvers) {
        return (agent, session) -> ToolResolver.combined(resolvers.get().stream()
                .map(each -> each.forSession(agent, session))
                .toList());
    }

    /** Tools that are the same for every agent and session. */
    static SessionToolResolver of(ToolResolver toolResolver) {
        return (agent, session) -> toolResolver;
    }
}
