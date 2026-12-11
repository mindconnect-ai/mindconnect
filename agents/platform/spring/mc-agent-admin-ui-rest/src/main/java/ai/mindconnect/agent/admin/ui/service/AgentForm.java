package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.ui.component.AgentFormComponent;
import ai.mindconnect.agent.api.service.AgentEdit;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.admin.ui.view.AgentSetting;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.ui.model.UiNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads the agent form and the tool form: what was submitted, as the edit of
 * the agent or the tool to save. What an edit means for the stored agent is
 * {@link ai.mindconnect.agent.api.service.AgentService}'s business; this only
 * says which field feeds which setting.
 */
public final class AgentForm {

    private final ObjectMapper mapper;

    public AgentForm(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * What the user changed in the form, as an {@link AgentEdit}: each field whose sent value differs from what
     * {@code shown} — the form as rendered — held for it. Every other field is left out, so the agent keeps it
     * exactly, whatever the form could show of it; the tools are not the form's.
     *
     * @throws IllegalArgumentException for a changed memory setting that is no JSON object
     */
    public AgentEdit edit(UiNode shown, FormBody body) {
        Set<String> changed = FormChanges.changed(shown, body);
        AgentEdit edit = AgentEdit.none();
        if (changed.contains("name")) edit = edit.withName(text(body, "name"));
        if (changed.contains("description")) edit = edit.withDescription(text(body, "description"));
        if (changed.contains("systemPrompt")) edit = edit.withSystemPrompt(text(body, "systemPrompt"));
        // The name of an LLM configuration is the model's name to the gateway; blank is none, which is refused.
        if (changed.contains("llmConfigName")) edit = edit.withLlmConfigName(text(body, "llmConfigName"));
        if (changed.contains("maxIterations")) edit = edit.withMaxIterations(body.numOrNull("maxIterations"));
        if (changed.contains(AgentFormComponent.MAX_TOOL_RESULT_CHARS)) {
            // Blank is the default page: no entry, so a later default reaches this agent too.
            Integer page = body.numOrNull(AgentFormComponent.MAX_TOOL_RESULT_CHARS);
            edit = edit.withMaxToolResultChars(page != null && page > 0 ? page : 0);
        }
        if (changed.contains(AgentFormComponent.MEMORY_CONFIG)) {
            edit = edit.withMemory(memory(text(body, AgentFormComponent.MEMORY_CONFIG)));
        }
        if (changed.contains(AgentFormComponent.SKILLS_MODE) || changed.contains("skills")) {
            edit = edit.withSkills(new AgentEdit.Skills(
                    AgentFormComponent.skillsMode(body.str(AgentFormComponent.SKILLS_MODE)), body.strList("skills")));
        }
        if (changed.contains("subAgents")) edit = edit.withSubAgents(body.strList("subAgents"));
        if (changed.contains(AgentMetadata.CALLABLE)) {
            edit = edit.withCallable(Boolean.TRUE.equals(body.bool(AgentMetadata.CALLABLE)));
        }
        if (changed.contains("responseReviewers")) edit = edit.withResponseReviewers(body.strList("responseReviewers"));
        // Blank is none: the default rubric, symbol and greeting.
        if (changed.contains("group")) edit = edit.withGroup(machineName(body, "group"));
        if (changed.contains("icon")) edit = edit.withIcon(machineName(body, "icon"));
        if (changed.contains("welcomeMessage")) {
            String message = text(body, "welcomeMessage");
            edit = edit.withWelcomeMessage(message.isBlank() ? "" : message);
        }
        return edit;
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
