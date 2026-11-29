package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

import java.util.function.Consumer;

/**
 * One chat call inside the gateway, with the config that governs it beside what the
 * model receives. Retry, rate limit and the choice of the provider's model are
 * decided by that config, which a model must not see; so they wrap this call rather
 * than the model, and the model gets only the endpoint and the request.
 */
interface LlmChatModelCall {

    void chatStreaming(LlmConfig config, LlmModelEndpoint endpoint, LlmChatModelRequest request,
                       Consumer<LlmChatStreamChunk> handler, Cancellation cancellation, LlmCallListener listener);
}
