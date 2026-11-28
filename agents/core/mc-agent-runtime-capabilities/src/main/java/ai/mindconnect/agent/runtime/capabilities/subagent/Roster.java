package ai.mindconnect.agent.runtime.capabilities.subagent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.capabilities.service.SubAgentToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;

/**
 * Whom an agent may hand a task to in a session: the agents the session's
 * project brings, then the ones the agent names and that may be called. A
 * project's agent stands in for a named one of the same name — the project is
 * right about its own reviewer.
 */
final class Roster {

    private final AgentDefinition caller;
    private final SessionAgentResolver agents;
    private final Supplier<List<ProjectAgentSource>> projects;

    Roster(AgentDefinition caller, SessionAgentResolver agents, Supplier<List<ProjectAgentSource>> projects) {
        this.caller = caller;
        this.agents = agents;
        this.projects = projects;
    }

    /** The agents the caller may call in this session, as the sub-agent tools read them. */
    AgentResolver forSession(Session session) {
        return () -> {
            List<AgentDefinition> entries = new ArrayList<>();
            projects.get().forEach(source -> source.agents(caller, session).stream()
                    .filter(agent -> named(entries, agent.name()).isEmpty())
                    .forEach(agent -> entries.add(agent.with(SubAgentToolResolver.ORIGIN, "this project"))));
            AgentResolver available = agents.forSession(session);
            for (String name : SubAgentPlugin.subAgentsOf(caller)) {
                if (named(entries, name).isEmpty()) {
                    available.resolve(name).filter(SubAgentPlugin::callable).ifPresent(entries::add);
                }
            }
            return entries;
        };
    }

    private static Optional<AgentDefinition> named(List<AgentDefinition> entries, String name) {
        return entries.stream().filter(entry -> entry.name().equalsIgnoreCase(name)).findFirst();
    }
}
