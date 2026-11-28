package ai.mindconnect.agent.loop.adapter.llm;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.llm.runtime.api.domain.LlmMessage;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.domain.ToolDefinition;

/**
 * An agent's model settings as a request to the LLM gateway: which config,
 * how warm, how long, how hard to think. The one place both the loop's model
 * adapter and the session's gateway read them, so an agent's model means the
 * same in either.
 */
public final class LlmRequestMapper {

    private LlmRequestMapper() {
    }

    /**
     * @param defaultConfig the config for settings that name no model; {@code null}
     *                      leaves it to the gateway
     */
    public static LlmRequest streaming(ModelSettings settings, String defaultConfig, List<LlmMessage> messages,
                                       List<ToolDefinition> tools) {
        Map<String, Object> additional = new LinkedHashMap<>(settings.extra());
        if (settings.reasoningEffort() != null) {
            additional.put("reasoning_effort", settings.reasoningEffort());
        }
        // -1 leaves temperature and output limit to the LLM config.
        return new LlmRequest(settings.model() != null ? settings.model() : defaultConfig, messages, tools,
                settings.temperature() == null ? -1 : settings.temperature(),
                settings.maxOutputTokens() == null ? -1 : settings.maxOutputTokens(),
                true, additional);
    }
}
