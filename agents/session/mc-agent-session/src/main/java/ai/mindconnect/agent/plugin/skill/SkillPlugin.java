package ai.mindconnect.agent.plugin.skill;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Skills in a session: the same as in a bare loop — the agent
 * reads a list of what there is in its instructions and loads one when it
 * needs it — with the skills taken from every {@link SessionSkillResolver}
 * someone contributes, for the session and as far as the agent picks them.
 * Each skill loaded is told to whoever follows the session as a
 * {@link SkillLoaded}, with where it was found.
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
        SessionSkillResolver every = SessionSkillResolver.combinedEachTime(() -> registry.all(SessionSkillResolver.class));
        registry.contribute(SessionToolResolver.class,
                (agent, session) -> new SkillToolResolver(picked(agent, every.forSession(session))));
        registry.after(SessionHook.INSTRUCTIONS, (context, instructions) -> {
            String listing = new SkillToolResolver(picked(context.agent(), every.forSession(context.session())))
                    .listing();
            return listing.isBlank() ? instructions : instructions + "\n\n" + listing;
        });
        // Offered without the agent naming it: an agent that has skills must be able to load them.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            List<ToolDefinition> skillTool = new SkillToolResolver(
                    picked(context.agent(), every.forSession(context.session()))).toolDefinitions();
            if (skillTool.isEmpty() || tools.stream().anyMatch(tool -> SkillToolResolver.TOOL.equals(tool.name()))) {
                return tools;
            }
            List<ToolDefinition> offered = new ArrayList<>(tools);
            offered.addAll(skillTool);
            return offered;
        });
        registry.after(SessionHook.TOOL_CALL, (invocation, output) -> {
            if (SkillToolResolver.TOOL.equals(invocation.call().toolName())
                    && output instanceof ToolOutput.Completed done && !done.failed()) {
                AgentContext context = invocation.context();
                picked(context.agent(), every.forSession(context.session()))
                        .resolve(String.valueOf(invocation.call().arguments().get("name")))
                        .ifPresent(skill -> registry.find(SessionEventPublisher.class).ifPresent(events ->
                                events.publish(SessionEvent.of(context.session().id(), Optional.ofNullable(context.turnId()), Optional.empty(),
                                        new SkillLoaded(skill.name(), skill.origin())))));
            }
            return output;
        });
    }

    private static String text(Map<String, Object> details, String key) {
        return details.get(key) instanceof String text ? text : null;
    }

    /** The skills there are for the session that this agent may load; one it did not pick it cannot load either. */
    private static SkillResolver picked(AgentDefinition agent, SkillResolver skillResolver) {
        Optional<List<String>> picked = agent.skills();
        return () -> skillResolver.all().stream()
                .filter(skill -> picked.map(names -> names.stream().anyMatch(skill.name()::equalsIgnoreCase)).orElse(true))
                .toList();
    }
}
