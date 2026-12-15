package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.ui.common.FormDiff;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.ui.shared.FormBody;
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
 * Agent screens: reads the submitted agent form and tool form as the change of the agent or tool
 * binding to save; the voice section's speech configs and greeting go into the agent's voice map beside what else it holds,
 * and the search-index checkbox into the agent's indexing of uploads.
 */
final class AgentFormReader {

    private final ObjectMapper mapper;

    public AgentFormReader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public UnaryOperator<ManagedAgent> edit(UiNode shown, FormBody body) {
        Set<String> changed = FormDiff.changed(shown, body);
        Map<String, Object> parsedMemory = changed.contains(AgentFormComponent.MEMORY_CONFIG)
                ? memorySettingOrNone(sentTextOrNull(body, AgentFormComponent.MEMORY_CONFIG)) : null;
        return agent -> {
            AgentDefinition definition = agent.definition();
            if (changed.contains("name")) definition = definition.withName(sentTextOrNull(body, "name"));
            if (changed.contains("description")) definition = definition.withDescription(sentTextOrNull(body, "description"));
            if (changed.contains("systemPrompt")) definition = definition.withInstructions(sentTextOrNull(body, "systemPrompt"));
            if (changed.contains("llmConfigName")) definition = definition.withModel(sentTextOrNull(body, "llmConfigName"));
            Integer rounds = body.numOrNull("maxIterations");
            if (changed.contains("maxIterations") && rounds != null) definition = definition.withMaxRounds(rounds);
            if (changed.contains(AgentFormComponent.MAX_TOOL_RESULT_CHARS)) {
                Integer toolResultPageOrDefault = body.numOrNull(AgentFormComponent.MAX_TOOL_RESULT_CHARS);
                definition = definition.withMetadata(ToolResultPlugin.MAX_RESULT_CHARS,
                        toolResultPageOrDefault != null && toolResultPageOrDefault > 0 ? toolResultPageOrDefault : null);
            }
            if (parsedMemory != null) {
                definition = definition.withMetadata(MemoryPlugin.MEMORY, parsedMemory.isEmpty() ? null : parsedMemory);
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
            if (changed.contains(Indexing.METADATA_KEY)) {
                Indexing uploadIndexing = Boolean.TRUE.equals(body.bool(Indexing.METADATA_KEY))
                        ? Indexing.SEARCH_INDEX : Indexing.NONE;
                definition = definition.withMetadata(uploadIndexing.writeTo(definition.metadata()));
            }
            if (changed.contains("responseReviewers")) {
                definition = ResponseReviewPlugin.withReviewers(definition, body.strList("responseReviewers"));
            }
            if (changed.contains(AgentVoiceSetting.SPEECH_TO_TEXT) || changed.contains(AgentVoiceSetting.TEXT_TO_SPEECH)
                    || changed.contains(AgentVoiceSetting.GREETING)) {
                AgentVoiceSetting chosen = AgentVoiceSetting.ofAgent(definition.metadata());
                if (changed.contains(AgentVoiceSetting.SPEECH_TO_TEXT)) {
                    chosen = chosen.withSpeechToText(body.str(AgentVoiceSetting.SPEECH_TO_TEXT));
                }
                if (changed.contains(AgentVoiceSetting.TEXT_TO_SPEECH)) {
                    chosen = chosen.withTextToSpeech(body.str(AgentVoiceSetting.TEXT_TO_SPEECH));
                }
                if (changed.contains(AgentVoiceSetting.GREETING)) {
                    chosen = chosen.withGreeting(body.str(AgentVoiceSetting.GREETING));
                }
                definition = definition.withMetadata(chosen.writeTo(definition.metadata()));
            }
            return agent.withDefinition(definition).shownAs(
                    changed.contains("group") ? nonEmpty(machineName(body, "group")) : agent.group(),
                    changed.contains("icon") ? nonEmpty(machineName(body, "icon")) : agent.icon(),
                    changed.contains("welcomeMessage") ? nonEmpty(sentTextOrNull(body, "welcomeMessage").isBlank() ? ""
                            : sentTextOrNull(body, "welcomeMessage")) : agent.welcomeMessage());
        };
    }

    private static Optional<String> nonEmpty(String value) {
        return Optional.of(value).filter(given -> !given.isEmpty());
    }

    private static String machineName(FormBody body, String field) {
        return Objects.requireNonNullElse(AgentSetting.machineName(body.str(field)), "");
    }

    private static String sentTextOrNull(FormBody body, String field) {
        String value = body.str(field);
        return value == null ? "" : value;
    }

    private Map<String, Object> memorySettingOrNone(String json) {
        if (json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid memory config: " + e.getMessage(), e);
        }
    }

    public ToolBinding newTool(ToolBindingId toolId, FormBody body) {
        return changedTool(new ToolBinding("", false, Map.of()).withMetadata(ToolBindingId.METADATA_KEY, toolId.value()),
                body.data().keySet(), body);
    }

    public ToolBinding changedTool(ToolBinding stored, UiNode shown, FormBody body) {
        return changedTool(stored, FormDiff.changed(shown, body), body);
    }

    private ToolBinding changedTool(ToolBinding stored, Set<String> changed, FormBody body) {
        ToolBinding tool = stored;
        if (changed.contains("overrides")) {
            tool = tool.withOverrides(overridesOrNone(sentTextOrNull(body, "overrides")));
        }
        if (changed.contains("builtinName") || changed.contains("name")) {
            String builtin = body.str("builtinName");
            String name = body.str("name");
            if (name == null || name.isBlank()) name = builtin;
            if (name == null || name.equals("custom")) name = "";
            Map<String, Object> overrides = new LinkedHashMap<>(tool.overrides());
            if (!changed.contains("overrides")) {
                overrides.remove(ToolBinding.TOOL);
            }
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
            Integer perToolCapOrNone = body.numOrNull("maxResultChars");
            tool = tool.withMetadata(ToolBinding.MAX_RESULT_CHARS, perToolCapOrNone != null && perToolCapOrNone > 0
                    ? perToolCapOrNone : null);
        }
        return tool;
    }

    private Map<String, Object> overridesOrNone(String json) {
        if (json.isBlank()) return Map.of();
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("The overrides are no JSON object: " + e.getMessage(), e);
        }
    }
}
