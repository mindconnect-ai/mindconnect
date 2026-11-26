package ai.mindconnect.agent.loop.adapter.llm;

import java.util.function.Consumer;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.runtime.api.domain.Cancellation;
import ai.mindconnect.llm.runtime.api.domain.LlmRequest;
import ai.mindconnect.llm.runtime.api.domain.LlmStreamChunk;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;
import ai.mindconnect.llm.runtime.api.port.out.LlmCallListener;

/**
 * One provider with one config, as an {@link LlmChatService}: for a caller who holds
 * model and key itself and wants no config store, routing or retries. Every
 * request goes to the same config, whatever config name it carries; the config
 * is sent as it is, so its secrets must already be resolved.
 */
public final class LlmGatewayChatService implements LlmChatService {

    private final LlmGateway gateway;
    private final LlmConfig config;

    public LlmGatewayChatService(LlmGateway gateway, LlmConfig config) {
        this.gateway = gateway;
        this.config = config;
    }

    @Override
    public void chatStreaming(LlmRequest request, Consumer<LlmStreamChunk> handler, Cancellation cancellation,
                              LlmCallListener listener) {
        gateway.chatStreaming(config, request, handler, cancellation, listener);
    }
}
