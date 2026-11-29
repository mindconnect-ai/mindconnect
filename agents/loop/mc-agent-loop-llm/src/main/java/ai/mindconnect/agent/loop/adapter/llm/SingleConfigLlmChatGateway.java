package ai.mindconnect.agent.loop.adapter.llm;

import java.util.function.Consumer;

import ai.mindconnect.llm.gateway.service.LlmModelRequestMapper;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

/**
 * One chat model with one config, as an {@link LlmChatGateway}: for a caller who holds
 * model and key itself and wants no config store, routing or retries. Every
 * request goes to the same config, whatever config name it carries; the config's
 * defaults and the request's overrides are merged as the routing gateway merges them,
 * and its secrets must already be resolved.
 */
public final class SingleConfigLlmChatGateway implements LlmChatGateway {

    private final LlmChatModel chatModel;
    private final LlmConfig config;

    public SingleConfigLlmChatGateway(LlmChatModel chatModel, LlmConfig config) {
        this.chatModel = chatModel;
        this.config = config;
    }

    @Override
    public void chatStreaming(LlmChatGatewayRequest request, Consumer<LlmChatStreamChunk> handler,
                              Cancellation cancellation, LlmCallListener listener) {
        chatModel.chatStreaming(LlmModelRequestMapper.endpoint(config), LlmModelRequestMapper.chatRequest(config, request),
                handler, cancellation, event -> listener.onCall(event.withLlmConfigName(config.name())));
    }
}
