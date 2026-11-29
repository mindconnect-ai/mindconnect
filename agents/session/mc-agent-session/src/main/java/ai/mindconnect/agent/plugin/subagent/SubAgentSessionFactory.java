package ai.mindconnect.agent.plugin.subagent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.port.out.SessionSubAgentSource;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.out.ChildSessionFactory;

/**
 * Opens a sub-agent's session: the agent a name stands for among the
 * sub-agents the caller may call ({@link SubAgentPlugin#subAgentsCallableBy}),
 * a session of its own so that the sub-agent starts from the task alone and
 * its messages do not land in the caller's history, and of
 * the caller's metadata what the application said a sub-agent shares.
 */
final class SubAgentSessionFactory implements ChildSessionFactory {

    private final SessionAgentResolver agents;
    private final Supplier<List<SessionSubAgentSource>> projects;
    private final Supplier<SessionService> sessions;
    private final Predicate<String> inherited;
    private final int maxDepth;

    SubAgentSessionFactory(SessionAgentResolver agents, Supplier<List<SessionSubAgentSource>> projects,
                           Supplier<SessionService> sessions, Predicate<String> inherited, int maxDepth) {
        this.agents = agents;
        this.projects = projects;
        this.sessions = sessions;
        this.inherited = inherited;
        this.maxDepth = maxDepth;
    }

    @Override
    public Session open(AgentTask agentTask, AgentDefinition caller, Session callerSession, String callId) {
        AgentResolver callable = SubAgentPlugin.subAgentsCallableBy(caller, callerSession, agents, projects);
        AgentDefinition named = callable.resolve(agentTask.agentName()).orElseThrow(() ->
                new IllegalArgumentException("there is no agent named " + agentTask.agentName() + " you can call"));
        // What the sub-agent leaves open of its model settings — all of them, for an agent file that names no
        // model — it runs with its caller's, as a sub-agent in a bare loop runs on its caller's model.
        AgentDefinition agent = named.withModelSettings(named.modelSettings().over(caller.modelSettings()));
        if (depthOf(callerSession) + 1 > maxDepth) {
            throw new IllegalArgumentException("Sub-agent depth limit (" + maxDepth + ") exceeded");
        }
        Map<String, Object> metadata = new HashMap<>();
        callerSession.metadata().forEach((key, value) -> {
            if (inherited.test(key)) {
                metadata.put(key, value);
            }
        });
        metadata.put(Session.OPENED_BY_CALL, callId);
        return sessions.get().open(new SessionSpec(callerSession.userId(), callerSession.id(), agent, metadata));
    }

    /** How many sessions stand above this one: 0 for a session nobody opened for a task. */
    private int depthOf(Session session) {
        int depth = 0;
        Session above = session;
        // Never further than the limit: a chain cannot be deeper, and a broken one must not loop.
        while (above != null && above.parentId() != null && depth <= maxDepth) {
            depth++;
            above = sessions.get().find(above.parentId()).orElse(null);
        }
        return depth;
    }
}
