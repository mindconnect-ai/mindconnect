package ai.mindconnect.agent.loop.builder;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

/**
 * A model bundle that answers every OpenAI call with the model and key it was called with, and
 * counts its closes.
 */
final class EchoModelBundle implements LlmModelBundle {

    static final AtomicInteger closes = new AtomicInteger();

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModels() {
        LlmChatModel echo = (endpoint, request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta(request.model() + " with " + endpoint.apiKey()));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };
        return Map.of(new LlmModelProviderId(StandardLlmModelProvider.OPENAI.id()), echo);
    }

    @Override
    public void close() {
        closes.incrementAndGet();
    }
}
