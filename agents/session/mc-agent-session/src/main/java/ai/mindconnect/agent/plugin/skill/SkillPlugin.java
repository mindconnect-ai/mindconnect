package ai.mindconnect.agent.plugin.skill;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.loop.service.SkillToolResolver;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Skills in a session: the same as in a bare loop — the agent
 * reads a list of what there is in its instructions and loads one when it
 * needs it — with the skills taken from every {@link SessionSkillResolver}
 * someone contributes, for the session and as far as the agent picks them.
 */
public final class SkillPlugin implements Plugin {

    @Override
    public String name() {
        return "skills";
    }

    @Override
    public void install(PluginRegistry registry) {
        SessionSkillResolver every = SessionSkillResolver.firstOf(() -> registry.all(SessionSkillResolver.class));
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
    }

    /** The skills there are for the session that this agent may load; one it did not pick it cannot load either. */
    private static SkillResolver picked(AgentDefinition agent, SkillResolver skillResolver) {
        Optional<List<String>> picked = agent.skills();
        return () -> skillResolver.all().stream()
                .filter(skill -> picked.map(names -> names.contains(skill.name())).orElse(true))
                .toList();
    }
}
