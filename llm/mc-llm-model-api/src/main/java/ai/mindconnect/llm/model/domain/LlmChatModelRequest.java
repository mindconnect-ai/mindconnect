package ai.mindconnect.llm.model.domain;

import java.util.List;

/**
 * What a chat model sends its provider, every value resolved: the gateway has laid
 * the request's overrides over the config's defaults, so a model neither merges nor
 * knows which config, alias or fallback it serves. Temperature and output limit are
 * plain numbers because a config always has them; whether a model leaves one out
 * (a reasoning model takes no temperature) is the model's own protocol knowledge.
 *
 * @param model            the model's name at the provider ({@code claude-sonnet-4-6}, a deployment for Azure)
 * @param toolChoice       which of {@code tools} the model may call; {@link ToolChoice#AUTO} when null
 * @param additionalParams the merged provider-specific parameters
 */
public record LlmChatModelRequest(
        String model,
        List<LlmMessage> messages,
        List<ToolDefinition> tools,
        ToolChoice toolChoice,
        double temperature,
        int maxOutputTokens,
        LlmParameterMap additionalParams
) {
    public LlmChatModelRequest {
        if (tools == null) tools = List.of();
        if (toolChoice == null) toolChoice = ToolChoice.AUTO;
        if (additionalParams == null) additionalParams = LlmParameterMap.EMPTY;
    }
}
