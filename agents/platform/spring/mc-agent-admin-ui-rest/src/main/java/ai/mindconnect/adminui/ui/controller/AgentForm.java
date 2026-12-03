package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.AgentFormComponent;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.chatui.ui.controller.FormBody;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the agent form and the tool form: what was submitted, as the agent
 * or the tool to save. What a setting means in an agent's definition is each
 * capability's own business; this only says which field feeds which setting.
 */
final class AgentForm {

    private final ObjectMapper mapper;

    AgentForm(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * The agent with what the user changed in the form: each field whose sent value differs from what
     * {@code shown} — the form as rendered for {@code agent} — held for it. Every other field keeps the
     * agent's value exactly, whatever the form could show of it; the tools are not the form's.
     *
     * @throws IllegalArgumentException for a changed memory setting that is no JSON object or names a
     *         strategy there is none of
     */
    ManagedAgent agent(ManagedAgent agent, UiNode shown, FormBody body) {
        Set<String> changed = FormChanges.changed(shown, body);
        AgentDefinition definition = agent.definition();
        if (changed.contains("name")) {
            definition = new AgentDefinition(text(body, "name"), definition.description(), definition.instructions(),
                    definition.modelSettings(), definition.tools(), definition.maxRounds(), definition.metadata());
        }
        if (changed.contains("description")) definition = definition.withDescription(text(body, "description"));
        if (changed.contains("systemPrompt")) definition = definition.withInstructions(text(body, "systemPrompt"));
        if (changed.contains("llmConfigName")) {
            // The name of an LLM configuration is the model's name to the gateway; blank is the installation's.
            String llm = text(body, "llmConfigName");
            definition = definition.withModel(llm.isBlank() ? null : llm);
        }
        if (changed.contains("maxIterations")) definition = definition.withMaxRounds(body.num("maxIterations", definition.maxRounds()));
        if (changed.contains(AgentFormComponent.MAX_TOOL_RESULT_CHARS)) {
            // Blank is the default page: no entry, so a later default reaches this agent too.
            Integer page = body.numOrNull(AgentFormComponent.MAX_TOOL_RESULT_CHARS);
            definition = definition.withMetadata(ToolResultPlugin.MAX_RESULT_CHARS, page != null && page > 0 ? page : null);
        }
        if (changed.contains(AgentFormComponent.MEMORY_CONFIG)) {
            definition = definition.withMetadata(MemoryPlugin.MEMORY, memory(text(body, AgentFormComponent.MEMORY_CONFIG)));
        }
        if (changed.contains(AgentFormComponent.SKILLS_MODE) || changed.contains("skills")) {
            definition = switch (AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE))) {
                case AgentSetting.NONE -> definition.withSkills(List.of());
                case AgentSetting.SPECIFIC -> definition.withSkills(body.strList("skills"));
                default -> definition.withEverySkill();
            };
        }
        if (changed.contains("subAgents")) definition = definition.withSubAgents(body.strList("subAgents"));
        if (changed.contains(AgentMetadata.CALLABLE)) {
            definition = AgentMetadata.withCallable(definition, Boolean.TRUE.equals(body.bool(AgentMetadata.CALLABLE)));
        }
        if (changed.contains("responseReviewers")) {
            definition = ResponseReviewPlugin.withReviewers(definition, body.strList("responseReviewers"));
        }
        return agent.withDefinition(definition).shownAs(
                changed.contains("group") ? Optional.ofNullable(AgentSetting.machineName(body.str("group"))) : agent.group(),
                changed.contains("icon") ? Optional.ofNullable(AgentSetting.machineName(body.str("icon"))) : agent.icon(),
                changed.contains("welcomeMessage")
                        ? Optional.of(text(body, "welcomeMessage")).filter(message -> !message.isBlank())
                        : agent.welcomeMessage());
    }

    /** What a field says; the client sends an emptied field as nothing. */
    private static String text(FormBody body, String field) {
        String value = body.str(field);
        return value == null ? "" : value;
    }

    /**
     * The setting the form's Memory (JSON) field holds: blank is none, so the agent gets the default,
     * a later default included; content must be a JSON object the memory capability can read.
     */
    private Map<String, Object> memory(String json) {
        if (json.isBlank()) return null;
        Map<String, Object> memory;
        try {
            memory = mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid memory config: " + e.getMessage(), e);
        }
        MemoryPlugin.check(memory);
        return memory;
    }

    /** A new tool from what the form sent, under {@code toolId}: there is nothing stored for it to keep. */
    ToolBinding newTool(ToolBindingId toolId, FormBody body) {
        return tool(new ToolBinding("", false, Map.of()).withMetadata(ToolBindingId.METADATA_KEY, toolId.value()),
                body.data().keySet(), body);
    }

    /**
     * The stored tool with what the user changed in the form {@code shown} for it; every other entry
     * of the binding, the form's fields or not, stays.
     *
     * @throws IllegalArgumentException for changed overrides that are no JSON object
     */
    ToolBinding tool(ToolBinding stored, UiNode shown, FormBody body) {
        return tool(stored, FormChanges.changed(shown, body), body);
    }

    private ToolBinding tool(ToolBinding stored, Set<String> changed, FormBody body) {
        ToolBinding tool = stored;
        if (changed.contains("overrides")) {
            tool = tool.withOverrides(overrides(text(body, "overrides")));
        }
        if (changed.contains("builtinName") || changed.contains("name")) {
            String builtin = body.str("builtinName");
            String name = body.str("name");
            if (name == null || name.isBlank()) name = builtin;
            if (name == null || name.equals("custom")) name = "";
            Map<String, Object> overrides = new LinkedHashMap<>(tool.overrides());
            if (!changed.contains("overrides")) {
                overrides.remove(ToolBinding.TOOL);         // the alias of the name the tool had
            }
            // Renamed builtin: the custom name is what the LLM sees; the alias
            // override keeps resolution pointing at the selected registry tool.
            if (builtin != null && !builtin.isBlank() && !builtin.equals("custom") && !builtin.equals(name)) {
                overrides.putIfAbsent(ToolBinding.TOOL, builtin);
            }
            tool = new ToolBinding(name, tool.deferred(), tool.metadata()).withOverrides(overrides);
        }
        if (changed.contains("description")) {
            tool = tool.withDescription(body.str("description"));
        }
        if (changed.contains("deferred")) {
            tool = new ToolBinding(tool.name(), Boolean.TRUE.equals(body.bool("deferred")), tool.metadata());
        }
        if (changed.contains("needsApproval")) {
            tool = tool.withNeedsApproval(Boolean.TRUE.equals(body.bool("needsApproval")));
        }
        if (changed.contains("maxResultChars")) {
            // Blank: no per-tool cap (the runtime safety cap still applies).
            Integer limit = body.numOrNull("maxResultChars");
            tool = tool.withMetadata(ToolBinding.MAX_RESULT_CHARS, limit != null && limit > 0 ? limit : null);
        }
        return tool;
    }

    /** The overrides the form's JSON field holds; blank is none. */
    private Map<String, Object> overrides(String json) {
        if (json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("The overrides are no JSON object: " + e.getMessage(), e);
        }
    }
}
