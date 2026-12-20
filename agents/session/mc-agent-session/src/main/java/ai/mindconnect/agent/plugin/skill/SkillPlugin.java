package ai.mindconnect.agent.plugin.skill;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.domain.ToolOffer;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionSkillCatalog;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Skills in a session: the same as in a bare loop — the agent
 * reads a list of what there is in its instructions and loads one when it
 * needs it — with the skills taken from every {@link SessionSkillResolver}
 * someone contributes, for the session and as far as the agent picks them.
 * Each skill loaded is told to whoever follows the session as a
 * {@link SkillLoaded}, with where it was found. A skill the session's user
 * may not use, as the installation's access guard answers, is not there for it.
 * The same selection is handed out as the {@link SessionSkillCatalog}.
 */
public final class SkillPlugin implements Plugin {

    /** The kind of event a loaded skill is told as; read with {@code event.as(SkillPlugin.SKILL_LOADED)}. */
    public static final EventType<SkillLoaded> SKILL_LOADED = new EventType<>("skill.loaded",
            details -> new SkillLoaded(text(details, "name"), text(details, "origin")));

    /**
     * An agent loaded a skill.
     *
     * @param origin where the skill was found, as {@link ai.mindconnect.agent.loop.domain.SkillDefinition#origin()}
     *               says it; {@code null} where its source says nothing
     */
    public record SkillLoaded(String name, String origin) implements StreamEvent {
        @Override public String kind() {
            return SKILL_LOADED.kind();
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("name", name, "origin", origin);
        }
    }

    @Override
    public String name() {
        return "skills";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PluginTool.class, PluginTool.offered(SkillToolResolver.TOOL));
        SessionSkillResolver every = SessionSkillResolver.combinedEachTime(() -> registry.all(SessionSkillResolver.class));
        SessionSkillCatalog catalog = (agent, session) -> picked(agent, every.forSession(session), usable(registry, session));
        registry.provide(SessionSkillCatalog.class, () -> catalog);
        registry.contribute(SessionToolResolver.class,
                (agent, session) -> new SkillToolResolver(catalog.usableBy(agent, session)));
        registry.after(SessionHook.INSTRUCTIONS, (context, instructions) -> {
            String listing = new SkillToolResolver(catalog.usableBy(context.agent(), context.session())).listing();
            return listing.isBlank() ? instructions : instructions + "\n\n" + listing;
        });
        // Offered without the agent naming it: an agent that has skills must be able to load them.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> ToolOffer.adding(tools,
                new SkillToolResolver(catalog.usableBy(context.agent(), context.session())).toolDefinitions()));
        registry.after(SessionHook.TOOL_CALL, (invocation, output) -> {
            Optional<String> loaded = loadedSkill(invocation);
            if (loaded.isPresent() && output instanceof ToolOutput.Completed done && !done.failed()) {
                AgentContext context = invocation.context();
                catalog.usableBy(context.agent(), context.session())
                        .resolve(loaded.get())
                        .ifPresent(skill -> registry.find(SessionEventPublisher.class).ifPresent(events ->
                                events.publish(TurnEvent.of(context.session().id(), Optional.ofNullable(context.turnId()), Optional.empty(),
                                        new SkillLoaded(skill.name(), skill.origin())))));
            }
            return output;
        });
    }

    /**
     * The skill a call loads, empty for a call of another tool: the call may come under the name an agent's
     * binding gives the skill tool, with the skill's name fixed by that binding.
     */
    private static Optional<String> loadedSkill(ToolInvocation invocation) {
        ToolCall call = invocation.call();
        if (!SkillToolResolver.TOOL.equals(call.tool())) {
            return Optional.empty();
        }
        Optional<ToolBinding> binding = invocation.context().agent().binding(call.toolName());
        Map<String, Object> arguments = new HashMap<>(call.arguments());
        binding.ifPresent(bound -> arguments.putAll(bound.fixedParameters()));
        return Optional.of(String.valueOf(arguments.get("name")));
    }

    private static String text(Map<String, Object> details, String key) {
        return details.get(key) instanceof String text ? text : null;
    }

    /**
     * The skills there are for the session that this agent may load: one it did not pick it cannot load
     * either, nor one the session's user may not use.
     */
    private static SkillResolver picked(AgentDefinition agent, SkillResolver skillResolver, Predicate<String> usable) {
        Optional<List<String>> picked = agent.skills();
        return () -> skillResolver.all().stream()
                .filter(skill -> picked.map(names -> names.stream().anyMatch(skill.name()::equalsIgnoreCase)).orElse(true))
                .filter(skill -> usable.test(skill.name()))
                .toList();
    }

    /**
     * Whether the session's user may {@link AccessAction#USE use} a skill, as the installation's access guard
     * answers where there is one; a session without a user is the system's, and uses every skill.
     */
    private static Predicate<String> usable(PluginRegistry registry, Session session) {
        UserId user = session.userId();
        if (user == null) {
            return name -> true;
        }
        Optional<AccessGuard> guard = registry.find(AccessGuard.class);
        return name -> guard.map(found -> found.allows(user, AccessAction.USE, AccessResource.Skill.of(name))).orElse(true);
    }
}
