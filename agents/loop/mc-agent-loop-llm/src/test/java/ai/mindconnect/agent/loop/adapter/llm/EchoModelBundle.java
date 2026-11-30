package ai.mindconnect.agent.loop.adapter.llm;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;

/**
 * A model bundle that answers every OpenAI call with the model and key it was called with, and
 * counts its closes.
 */
public final class EchoModelBundle implements LlmModelBundle {

    static final AtomicInteger closes = new AtomicInteger();

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModel() {
        LlmChatModel echo = (endpoint, request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta(request.model() + " with " + endpoint.apiKey()));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };
        return Map.of(StandardLlmModelProvider.OPENAI.providerId(), echo);
    }

    @Override
    public void close() {
        closes.incrementAndGet();
    }
}
