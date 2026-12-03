package ai.mindconnect.llm.gateway.domain;

import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.ToolChoice;
import ai.mindconnect.llm.model.domain.ToolDefinition;

import java.util.List;
import java.util.Map;

/**
 * What a caller sends the chat gateway: the name of the config to route at, the
 * conversation, the tools, and what this one call wants differently from the
 * config. The gateway lays the overrides over the config's defaults once and hands
 * the model a request with every value resolved, so nothing here is read by a model.
 *
 * @param configName       the config's name, or the name of an alias pointing at it
 * @param toolChoice       which of {@code tools} the model may call; {@link ToolChoice#AUTO} when null
 * @param temperature      overrides the config's default temperature; {@code null} keeps it
 * @param maxOutputTokens  overrides the config's output limit; {@code null} keeps it
 * @param additionalParams provider-specific parameters (Anthropic's {@code thinking} and
 *                         {@code effort}, OpenAI's {@code reasoning_effort}), laid over the
 *                         config's own with these keys winning; never null
 */
public record LlmChatGatewayRequest(
        String configName,
        List<LlmMessage> messages,
        List<ToolDefinition> tools,
        ToolChoice toolChoice,
        Double temperature,
        Integer maxOutputTokens,
        Map<String, Object> additionalParams
) {
    public LlmChatGatewayRequest {
        if (tools == null) tools = List.of();
        if (toolChoice == null) toolChoice = ToolChoice.AUTO;
        if (additionalParams == null) additionalParams = Map.of();
    }

    public static LlmChatGatewayRequest of(String configName, List<LlmMessage> messages) {
        return new LlmChatGatewayRequest(configName, messages, List.of(), ToolChoice.AUTO, null, null, Map.of());
    }

    public static LlmChatGatewayRequest of(String configName, List<LlmMessage> messages, List<ToolDefinition> tools) {
        return new LlmChatGatewayRequest(configName, messages, tools, ToolChoice.AUTO, null, null, Map.of());
    }

    public LlmChatGatewayRequest withMessages(List<LlmMessage> newMessages) {
        return new LlmChatGatewayRequest(configName, newMessages, tools, toolChoice, temperature, maxOutputTokens, additionalParams);
    }

    public LlmChatGatewayRequest withAdditionalParams(Map<String, Object> params) {
        return new LlmChatGatewayRequest(configName, messages, tools, toolChoice, temperature, maxOutputTokens, params);
    }
}
