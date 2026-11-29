package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Hands a call to the chat model of the provider its config names, by the provider's
 * id, so that a config read back from storage finds its model. The innermost step
 * of the gateway's chat call: everything around it has already decided whether and
 * when the call goes out.
 */
final class LlmChatModelSelector implements LlmChatModelCall {

    private final Map<LlmModelProviderId, LlmChatModel> chatModelByProvider;

    LlmChatModelSelector(Map<LlmModelProviderId, LlmChatModel> chatModelByProvider) {
        this.chatModelByProvider = Map.copyOf(chatModelByProvider);
    }

    @Override
    public void chatStreaming(LlmConfig config, LlmModelEndpoint endpoint, LlmChatModelRequest request,
                              Consumer<LlmChatStreamChunk> handler, Cancellation cancellation,
                              LlmCallListener listener) {
        modelFor(config).chatStreaming(endpoint, request, handler, cancellation, listener);
    }

    /** @throws IllegalArgumentException if no chat model is registered for the config's provider */
    private LlmChatModel modelFor(LlmConfig config) {
        LlmModelProviderId providerId = config.provider() == null ? null : config.provider().providerId();
        LlmChatModel chatModel = providerId == null ? null : chatModelByProvider.get(providerId);
        if (chatModel == null) {
            throw new IllegalArgumentException("No LlmChatModel registered for provider: " + providerId
                    + " (config: " + config.name() + ")");
        }
        return chatModel;
    }
}
