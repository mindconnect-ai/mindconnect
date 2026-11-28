package ai.mindconnect.agent.loop.adapter.llm;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGatewayProvider;
import ai.mindconnect.llm.runtime.api.domain.FinishReason;
import ai.mindconnect.llm.runtime.api.domain.LlmStreamChunk;

/**
 * A gateway provider the {@link java.util.ServiceLoader} finds on this module's test classpath:
 * it answers every OpenAI call with the model and key it was called with, and counts its closes.
 */
public final class EchoGatewayProvider implements LlmGatewayProvider {

    static final AtomicInteger closes = new AtomicInteger();

    @Override
    public Map<LlmProvider, LlmGateway> chatGateway() {
        LlmGateway echo = (config, request, handler, cancellation, listener) -> {
            handler.accept(new LlmStreamChunk.TextDelta(config.model() + " with " + config.apiKey()));
            handler.accept(new LlmStreamChunk.Done(FinishReason.STOP, 1, 1));
        };
        return Map.of(StandardLlmProvider.OPENAI, echo);
    }

    @Override
    public void close() {
        closes.incrementAndGet();
    }
}
