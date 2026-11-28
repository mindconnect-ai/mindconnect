package ai.mindconnect.agent.capabilities.service;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/** Gives the agent a skill's instructions when it asks for them, instead of carrying all of them in every call. */
final class LoadSkillTool implements Tool {

    /** The name agents, prompts and stored bindings have always known the tool by. */
    static final String NAME = "skill";
    private static final String SKILL_NAME = "name";

    static final ToolDefinition DEFINITION = new ToolDefinition(NAME,
            "Loads a skill and returns its instructions. Call it before doing what the skill is for.",
            Map.of("type", "object",
                    "properties", Map.of(SKILL_NAME, Map.of("type", "string", "description", "The skill's name")),
                    "required", List.of(SKILL_NAME)));

    private final SkillResolver skillResolver;

    LoadSkillTool(SkillResolver skillResolver) {
        this.skillResolver = skillResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        String name = String.valueOf(call.arguments().get(SKILL_NAME));
        return skillResolver.resolve(name)
                .map(SkillDefinition::loadedInstructions)
                .map(ToolOutput::ok)
                .orElseGet(() -> ToolOutput.failed("Error: there is no skill named " + name));
    }
}
