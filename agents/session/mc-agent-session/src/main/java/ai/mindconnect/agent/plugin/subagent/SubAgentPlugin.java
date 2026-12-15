package ai.mindconnect.agent.plugin.subagent;

import java.util.ArrayList;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.plugin.setting.Setting;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolOffer;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.SystemSessionRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Sub-agents: an agent that names sub-agents, or works in a session that
 * brings some ({@link SessionSubAgentSource}), gets {@code run_agent} to hand
 * one of them a task, {@code run_agents} to hand out several at once,
 * {@code send_to_agent} to continue a sub-agent in the session it has and
 * {@code list_agents} to see who there is, and a child session may write to
 * the one it came from. All are ordinary tools; the turn service only knows that
 * a tool may hand its call to other turns.
 *
 * <p>One tool with the agent as a parameter and not a tool per agent: the
 * model learns once what delegating is, an agent may be named like a tool,
 * and the list of tools stays the same when an agent comes or goes.
 */
public final class SubAgentPlugin implements Plugin {

    /** How deep sub-agents may call sub-agents where nothing else is said. */
    public static final int DEFAULT_MAX_DEPTH = 5;

    /**
     * How many sessions deep a sub-agent may be: 1 lets an agent call sub-agents that call nobody.
     * A chain that never ends costs without limit, so there is one.
     */
    public static final Setting<Integer> MAX_DEPTH = Setting.number("agent.sub-agents.max-depth",
            "how many sessions deep a sub-agent may be").defaultsTo(DEFAULT_MAX_DEPTH);


    /**
     * The tools this plugin brings as a catalog lists them: as an agent in a session gets them, for no
     * caller, so without the names of agents.
     */
    public static List<ToolDefinition> catalogued() {
        List<ToolDefinition> tools = new ArrayList<>(SubAgentToolResolver.catalogued());
        tools.add(SendToAgentTool.DEFINITION);
        tools.add(SendToParentTool.DEFINITION);
        return List.copyOf(tools);
    }

    @Override
    public String name() {
        return "sub-agents";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(MAX_DEPTH);
    }

    @Override
    public void install(PluginRegistry registry) {
        catalogued().forEach(tool -> registry.contribute(PluginTool.class, PluginTool.offered(tool.name())));
        SessionAgentResolver sessionAgentResolver = SessionAgentResolver.combinedEachTime(() -> registry.all(SessionAgentResolver.class));
        Supplier<List<SessionSubAgentSource>> projects = () -> registry.all(SessionSubAgentSource.class);
        Supplier<TurnService> turns = registry.supplier(TurnService.class);

        Supplier<ChildSessionFactory> children = registry.supplier(ChildSessionFactory.class);

        registry.contribute(SessionToolResolver.class, (caller, session) -> {
            ToolResolver sendToParent = ToolResolver.of(List.of(new SendToParentTool(turns, session)));
            return unlisted(!delegates(caller, session, projects) ? sendToParent : ToolResolver.combined(List.of(
                    sendToParent, ToolResolver.of(List.of(new SendToAgentTool(children, session))),
                    new SubAgentToolResolver(subAgentsCallableBy(caller, session, sessionAgentResolver, projects), true))));
        });
        registry.provide(ChildSessionFactory.class, () -> new SubAgentSessionFactory(sessionAgentResolver, projects,
                registry.supplier(SessionService.class),
                // A caller's children are found whoever the turn runs for.
                SystemSessionRepository.of(registry),
                // Not a default of its own: one this plugin offered would win over the management level's.
                registry.find(SubAgentInheritance.class).orElse(key -> true)::inherits, registry.getSetting(MAX_DEPTH)));

        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            List<ToolDefinition> added = new ArrayList<>();
            if (delegates(context.agent(), context.session(), projects)) {
                List<ToolDefinition> subAgentTools = new SubAgentToolResolver(
                        subAgentsCallableBy(context.agent(), context.session(), sessionAgentResolver, projects), true).toolDefinitions();
                added.addAll(subAgentTools);
                // Offered where run_agent is: whoever can open a sub-agent session can continue one.
                if (!subAgentTools.isEmpty()) {
                    added.add(SendToAgentTool.DEFINITION);
                }
            }
            if (context.session().parentId().isPresent()) {
                added.add(SendToParentTool.DEFINITION);
            }
            return ToolOffer.adding(tools, added);
        });
    }

    /**
     * Whom an agent may hand a task to in a session, as the sub-agent tools read
     * them: the agents the session's project brings, then the ones the agent
     * names and that may be called. A project's agent stands in for a named one
     * of the same name — the project is right about its own reviewer. An agent the
     * session brings is not offered to itself: a project's verifier would otherwise call itself.
     */
    static AgentResolver subAgentsCallableBy(AgentDefinition caller, Session session, SessionAgentResolver sessionAgentResolver,
                                             Supplier<List<SessionSubAgentSource>> subAgentSources) {
        return () -> {
            List<AgentDefinition> entries = new ArrayList<>();
            subAgentSources.get().forEach(source -> source.subAgents(caller, session).stream()
                    .filter(agent -> other(caller, agent.name()) && named(entries, agent.name()).isEmpty())
                    .forEach(entries::add));
            AgentResolver available = sessionAgentResolver.forSession(session);
            for (String name : caller.subAgents()) {
                if (named(entries, name).isEmpty()) {
                    available.resolve(name).filter(AgentMetadata::callable).ifPresent(entries::add);
                }
            }
            return entries;
        };
    }

    /**
     * Whether an agent has anyone to hand a task to in a session: the agents it names, or the
     * ones the session brings — a project's reviewer is there without the program naming it.
     */
    private static boolean delegates(AgentDefinition caller, Session session,
                                     Supplier<List<SessionSubAgentSource>> subAgentSources) {
        return !caller.subAgents().isEmpty()
                || subAgentSources.get().stream().anyMatch(source -> source.subAgents(caller, session).stream()
                        .anyMatch(agent -> other(caller, agent.name())));
    }

    /** Whether the agent of that name is someone other than the caller. */
    private static boolean other(AgentDefinition caller, String name) {
        return !name.equalsIgnoreCase(caller.name());
    }

    private static Optional<AgentDefinition> named(List<AgentDefinition> entries, String name) {
        return entries.stream().filter(entry -> entry.name().equalsIgnoreCase(name)).findFirst();
    }

    /**
     * The tools by name, but none of them listed: they are offered at the
     * {@code TOOL_OFFER} hook, where the names a caller may call are known
     * for its session, and only to an agent that has sub-agents to call.
     */
    private static ToolResolver unlisted(ToolResolver named) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return List.of();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return named.resolve(name);
            }
        };
    }
}
