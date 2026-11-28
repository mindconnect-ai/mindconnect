package ai.mindconnect.agent.runtime.capabilities.skill;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.capabilities.service.SkillToolResolver;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.hook.RuntimeHook;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Skills in a session: the same capability as in a bare loop — the agent
 * reads a list of what there is in its instructions and loads one when it
 * needs it — with the skills taken from every {@link SessionSkillResolver}
 * someone contributes, for the session and as far as the agent picks them.
 */
public final class SkillPlugin implements Plugin {

    /**
     * The key in an agent's metadata that picks its skills: a list of skill
     * names. Without the key the agent may load every skill there is — one
     * added later is in reach without touching the agent; with an empty
     * list it has none, and is offered neither the list nor the tool.
     */
    public static final String SKILLS = "skills";

    /** The name of the tool that loads a skill, for whoever treats what it returns unlike other tool results. */
    public static final String TOOL = SkillToolResolver.TOOL;

    @Override
    public String name() {
        return "skills";
    }

    @Override
    public void install(PluginRegistry registry) {
        SessionSkillResolver every = SessionSkillResolver.firstOf(() -> registry.all(SessionSkillResolver.class));
        // The listing reaches the instructions through the resolver; the tool is offered below.
        registry.contribute(SessionToolResolver.class,
                (agent, session) -> new SkillToolResolver(picked(agent, every.forSession(session))));
        // Offered without the agent naming it: an agent that has skills must be able to load them.
        registry.after(RuntimeHook.TOOL_OFFER, (context, tools) -> {
            List<ToolDefinition> skillTool = new SkillToolResolver(
                    picked(context.agent(), every.forSession(context.session()))).tools();
            if (skillTool.isEmpty() || tools.stream().anyMatch(tool -> TOOL.equals(tool.name()))) {
                return tools;
            }
            List<ToolDefinition> offered = new ArrayList<>(tools);
            offered.addAll(skillTool);
            return offered;
        });
    }

    /** The skills there are for the session that this agent may load; one it did not pick it cannot load either. */
    private static SkillResolver picked(AgentDefinition agent, SkillResolver skillResolver) {
        Optional<List<String>> picked = skillsOf(agent);
        return () -> skillResolver.all().stream()
                .filter(skill -> picked.map(names -> names.contains(skill.name())).orElse(true))
                .toList();
    }

    /** The skills an agent may load; empty when it may load every skill, an empty list when none. */
    public static Optional<List<String>> skillsOf(AgentDefinition agent) {
        return agent.metadata().get(SKILLS) instanceof List<?> picked
                ? Optional.of(picked.stream().map(String::valueOf).toList()) : Optional.empty();
    }

    /** The agent with every skill in reach, also the ones added later: no entry at all. */
    public static AgentDefinition withEverySkill(AgentDefinition agent) {
        return agent.with(SKILLS, null);
    }

    /** The agent with only these skills in reach; an empty list is none. */
    public static AgentDefinition withSkills(AgentDefinition agent, List<String> names) {
        return agent.with(SKILLS, List.copyOf(names));
    }
}
