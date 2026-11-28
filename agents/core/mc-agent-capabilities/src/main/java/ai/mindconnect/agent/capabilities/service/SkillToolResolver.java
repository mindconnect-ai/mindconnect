package ai.mindconnect.agent.capabilities.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Skills as a capability: the tool that loads a skill, and in the
 * instructions a line for each skill there is, so the model knows when to
 * load one. Neither is offered while there is no skill to load.
 */
public final class SkillToolResolver implements ToolResolver {

    /** The name of the tool that loads a skill, for whoever treats what it returns unlike other tool results. */
    public static final String TOOL = LoadSkillTool.NAME;

    private final SkillResolver skillResolver;
    private final LoadSkillTool loadSkill;

    public SkillToolResolver(SkillResolver skillResolver) {
        this.skillResolver = skillResolver;
        this.loadSkill = new LoadSkillTool(skillResolver);
    }

    @Override
    public List<ToolDefinition> tools() {
        return skillResolver.all().isEmpty() ? List.of() : List.of(LoadSkillTool.DEFINITION);
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return TOOL.equals(name) ? Optional.of(loadSkill) : Optional.empty();
    }

    @Override
    public String instructions() {
        List<SkillDefinition> listed = skillResolver.all();
        if (listed.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder("## Skills\n\nLoad a skill with the `" + TOOL
                + "` tool before doing what it is for.\n");
        listed.forEach(skill -> text.append(skill.promptLine()).append('\n'));
        return text.toString().strip();
    }
}
