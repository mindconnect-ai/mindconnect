package ai.mindconnect.agent.plugin.subagent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;

/**
 * Opens a sub-agent's session: the agent a name stands for among the
 * sub-agents the caller may call ({@link SubAgentPlugin#subAgentsCallableBy}),
 * a session of its own so that the sub-agent starts from the task alone and
 * its messages do not land in the caller's history, and of
 * the caller's metadata what the application said a sub-agent shares.
 *
 * <p>Each sub-agent session has a name unique among its caller's — the one
 * the lead agent gave, or the agent's name with a number ({@code researcher-1})
 * — kept in its metadata, and found again only among the caller's own
 * sub-agent sessions.
 */
final class SubAgentSessionFactory implements ChildSessionFactory {

    private final SessionAgentResolver sessionAgentResolver;
    private final Supplier<List<SessionSubAgentSource>> projects;
    private final Supplier<SessionService> sessions;
    private final Supplier<SessionRepository> sessionRepository;
    private final Predicate<String> inherited;
    private final int maxDepth;

    SubAgentSessionFactory(SessionAgentResolver sessionAgentResolver, Supplier<List<SessionSubAgentSource>> projects,
                           Supplier<SessionService> sessions, Supplier<SessionRepository> sessionRepository,
                           Predicate<String> inherited, int maxDepth) {
        this.sessionAgentResolver = sessionAgentResolver;
        this.projects = projects;
        this.sessions = sessions;
        this.sessionRepository = sessionRepository;
        this.inherited = inherited;
        this.maxDepth = maxDepth;
    }

    @Override
    public List<Session> open(List<AgentTask> agentTasks, AgentDefinition caller, Session callerSession,
                              String callId) {
        AgentResolver callable = SubAgentPlugin.subAgentsCallableBy(caller, callerSession, sessionAgentResolver, projects);
        List<AgentDefinition> called = new ArrayList<>();
        for (AgentTask agentTask : agentTasks) {
            AgentDefinition named = callable.resolve(agentTask.agentName()).orElseThrow(() ->
                    new IllegalArgumentException("there is no agent named " + agentTask.agentName() + " you can call"));
            // What the sub-agent leaves open of its model settings — all of them, for an agent file that names no
            // model — it runs with its caller's, as a sub-agent in a bare loop runs on its caller's model.
            called.add(named.withModelSettings(named.modelSettings().over(caller.modelSettings())));
        }
        if (depthOf(callerSession) + 1 > maxDepth) {
            throw new IllegalArgumentException("Sub-agent depth limit (" + maxDepth + ") exceeded");
        }
        List<String> names = claimNames(agentTasks, called, callerSession);
        List<Session> opened = new ArrayList<>();
        try {
            for (int i = 0; i < agentTasks.size(); i++) {
                opened.add(sessions.get().open(new SessionSpec(callerSession.userId(), Optional.of(callerSession.id()),
                        called.get(i), metadata(callerSession, callId, names.get(i)))));
            }
        } finally {
            if (opened.size() < names.size()) {
                // A name whose session was never opened is free again.
                List<String> unused = names.subList(opened.size(), names.size());
                sessionRepository.get().update(callerSession.id(), current -> current.withMetadata(
                        Session.SUB_AGENT_SESSION_NAMES,
                        namesTaken(current).stream().filter(name -> !unused.contains(name)).toList()));
            }
        }
        return opened;
    }

    @Override
    public Session subAgentSession(String sessionName, Session callerSession) {
        List<Session> children = sessionRepository.get().findByParent(callerSession.id()).stream()
                .filter(child -> nameOf(child) != null)
                .toList();
        return children.stream()
                .filter(child -> sessionName.equalsIgnoreCase(nameOf(child)))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("you have no sub-agent session named " + sessionName
                        + (children.isEmpty() ? "; run_agent opens one"
                        : ". Yours: " + String.join(", ", children.stream().map(SubAgentSessionFactory::nameOf).toList()))));
    }

    /**
     * The name of each task's session, claimed in one step on the caller's session: a name the
     * lead agent gave and nobody has, or the agent's name with the first number still free.
     */
    private List<String> claimNames(List<AgentTask> agentTasks, List<AgentDefinition> called, Session callerSession) {
        List<String> names = new ArrayList<>();
        sessionRepository.get().update(callerSession.id(), current -> {
            names.clear();
            List<String> taken = new ArrayList<>(namesTaken(current));
            for (int i = 0; i < agentTasks.size(); i++) {
                String given = agentTasks.get(i).sessionName();
                if (given != null && contains(names, given)) {
                    throw new IllegalArgumentException("two tasks name the session " + given
                            + "; give each its own name");
                }
                if (given != null && contains(taken, given)) {
                    throw new IllegalArgumentException("you already have a sub-agent session named " + given
                            + "; continue it with send_to_agent, or give the new one another name");
                }
                String name = given != null ? given : firstFree(called.get(i).name(), taken);
                names.add(name);
                taken.add(name);
            }
            return current.withMetadata(Session.SUB_AGENT_SESSION_NAMES, taken);
        });
        return names;
    }

    /** What the session takes over from its caller's, and what it is called by. */
    private Map<String, Object> metadata(Session callerSession, String callId, String name) {
        Map<String, Object> metadata = new HashMap<>();
        callerSession.metadata().forEach((key, value) -> {
            if (inherited.test(key)) {
                metadata.put(key, value);
            }
        });
        // The caller's names are the caller's: the sub-agent names sessions of its own.
        metadata.remove(Session.SUB_AGENT_SESSION_NAMES);
        metadata.put(Session.OPENED_BY_CALL, callId);
        metadata.put(Session.SUB_AGENT_SESSION_NAME, name);
        return metadata;
    }

    private static String nameOf(Session child) {
        return child.metadata().get(Session.SUB_AGENT_SESSION_NAME) instanceof String name ? name : null;
    }

    private static List<String> namesTaken(Session session) {
        return session.metadata().get(Session.SUB_AGENT_SESSION_NAMES) instanceof List<?> taken
                ? taken.stream().map(String::valueOf).toList() : List.of();
    }

    private static String firstFree(String agentName, List<String> taken) {
        int number = 1;
        while (contains(taken, agentName + "-" + number)) {
            number++;
        }
        return agentName + "-" + number;
    }

    /** Names differ by more than case: a model writes {@code Copywriter-1} for {@code copywriter-1}. */
    private static boolean contains(List<String> names, String name) {
        return names.stream().anyMatch(name::equalsIgnoreCase);
    }

    /** How many sessions stand above this one: 0 for a session nobody opened for a task. */
    private int depthOf(Session session) {
        int depth = 0;
        Session above = session;
        // Never further than the limit: a chain cannot be deeper, and a broken one must not loop.
        while (above != null && above.parentId().isPresent() && depth <= maxDepth) {
            depth++;
            above = sessions.get().find(above.parentId().get()).orElse(null);
        }
        return depth;
    }
}
