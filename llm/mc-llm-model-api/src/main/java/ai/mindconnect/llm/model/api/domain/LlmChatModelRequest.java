package ai.mindconnect.llm.model.api.domain;

import java.util.List;

import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.model.api.domain.ToolDefinition;

/**
 * What a chat model sends its provider, every value resolved: the gateway has laid
 * the request's overrides over the config's defaults, so a model neither merges nor
 * knows which config, alias or fallback it serves. Temperature and output limit are
 * plain numbers because a config always has them; whether a model leaves one out
 * (a reasoning model takes no temperature) is the model's own protocol knowledge.
 *
 * @param model            the model's name at the provider ({@code claude-sonnet-4-6}, a deployment for Azure)
 * @param additionalParams the merged provider-specific parameters
 */
public record LlmChatModelRequest(
        String model,
        List<LlmMessage> messages,
        List<ToolDefinition> tools,
        double temperature,
        int maxOutputTokens,
        LlmParameterMap additionalParams
) {
    public LlmChatModelRequest {
        if (tools == null) tools = List.of();
        if (additionalParams == null) additionalParams = LlmParameterMap.EMPTY;
    }
}
