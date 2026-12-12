package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.component.AgentFormComponent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.admin.ui.view.AgentSetting;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * Reads the agent form and the tool form: what was submitted, as the change of
 * the agent or the tool to save, in the runtime's own terms. The rules every
 * agent keeps are {@link ai.mindconnect.agent.api.service.AgentService}'s
 * business; this only says which field feeds which setting.
 */
public final class AgentForm {

    private final ObjectMapper mapper;

    public AgentForm(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * What the user changed in the form, as a change of the stored agent: each field whose sent value differs
     * from what {@code shown} — the form as rendered — held for it is set, in the runtime's own terms. Every other
     * setting is left as stored, whatever the form could show of it; the tools are not the form's. A value the
     * runtime refuses — a blank name or model — is refused where the change is made.
     *
     * @throws IllegalArgumentException for a changed memory setting that is no JSON object
     */
    public UnaryOperator<ManagedAgent> edit(UiNode shown, FormBody body) {
        Set<String> changed = FormChanges.changed(shown, body);
        // Read before the change runs, so that a malformed field is refused before anything is saved.
        Map<String, Object> memory = changed.contains(AgentFormComponent.MEMORY_CONFIG)
                ? memory(text(body, AgentFormComponent.MEMORY_CONFIG)) : null;
        return agent -> {
            AgentDefinition definition = agent.definition();
            if (changed.contains("name")) definition = definition.withName(text(body, "name"));
            if (changed.contains("description")) definition = definition.withDescription(text(body, "description"));
            if (changed.contains("systemPrompt")) definition = definition.withInstructions(text(body, "systemPrompt"));
            // Another model, the rest of the model settings kept; blank is none, which the runtime refuses.
            if (changed.contains("llmConfigName")) definition = definition.withModel(text(body, "llmConfigName"));
            Integer rounds = body.numOrNull("maxIterations");
            if (changed.contains("maxIterations") && rounds != null) definition = definition.withMaxRounds(rounds);
            if (changed.contains(AgentFormComponent.MAX_TOOL_RESULT_CHARS)) {
                // Blank is the default page: no entry, so a later default reaches this agent too.
                Integer page = body.numOrNull(AgentFormComponent.MAX_TOOL_RESULT_CHARS);
                definition = definition.withMetadata(ToolResultPlugin.MAX_RESULT_CHARS,
                        page != null && page > 0 ? page : null);
            }
            if (memory != null) {
                // Blank is none: the default, a later default included.
                definition = definition.withMetadata(MemoryPlugin.MEMORY, memory.isEmpty() ? null : memory);
            }
            if (changed.contains(AgentFormComponent.SKILLS_MODE) || changed.contains("skills")) {
                definition = switch (AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE))) {
                    case AgentSetting.ALL -> definition.withEverySkill();
                    case AgentSetting.NONE -> definition.withSkills(List.of());
                    default -> definition.withSkills(body.strList("skills"));
                };
            }
            if (changed.contains("subAgents")) definition = definition.withSubAgents(body.strList("subAgents"));
            if (changed.contains(AgentMetadata.CALLABLE)) {
                definition = AgentMetadata.withCallable(definition, Boolean.TRUE.equals(body.bool(AgentMetadata.CALLABLE)));
            }
            if (changed.contains("responseReviewers")) {
                definition = ResponseReviewPlugin.withReviewers(definition, body.strList("responseReviewers"));
            }
            // Blank is none: the default rubric, symbol and greeting.
            return agent.withDefinition(definition).shownAs(
                    changed.contains("group") ? nonEmpty(machineName(body, "group")) : agent.group(),
                    changed.contains("icon") ? nonEmpty(machineName(body, "icon")) : agent.icon(),
                    changed.contains("welcomeMessage") ? nonEmpty(text(body, "welcomeMessage").isBlank() ? ""
                            : text(body, "welcomeMessage")) : agent.welcomeMessage());
        };
    }

    private static Optional<String> nonEmpty(String value) {
        return Optional.of(value).filter(given -> !given.isEmpty());
    }

    private static String machineName(FormBody body, String field) {
        return Objects.requireNonNullElse(AgentSetting.machineName(body.str(field)), "");
    }

    /** What a field says; the client sends an emptied field as nothing. */
    private static String text(FormBody body, String field) {
        String value = body.str(field);
        return value == null ? "" : value;
    }

    /**
     * The setting the form's Memory (JSON) field holds: blank is none, so the agent gets the default,
     * a later default included.
     */
    private Map<String, Object> memory(String json) {
        if (json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid memory config: " + e.getMessage(), e);
        }
    }

    /** A new tool from what the form sent, under {@code toolId}: there is nothing stored for it to keep. */
    public ToolBinding newTool(ToolBindingId toolId, FormBody body) {
        return tool(new ToolBinding("", false, Map.of()).withMetadata(ToolBindingId.METADATA_KEY, toolId.value()),
                body.data().keySet(), body);
    }

    /**
     * The stored tool with what the user changed in the form {@code shown} for it; every other entry
     * of the binding, the form's fields or not, stays.
     *
     * @throws IllegalArgumentException for changed overrides that are no JSON object
     */
    public ToolBinding tool(ToolBinding stored, UiNode shown, FormBody body) {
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
