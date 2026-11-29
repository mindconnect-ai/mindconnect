package ai.mindconnect.llm.gateway.api.port.in;

import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatResponse;
import ai.mindconnect.llm.model.api.domain.LlmChatResponseCollector;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;

import java.util.function.Consumer;

public interface LlmChatGateway {

    /**
     * Streams a chat completion. The handler receives chunks in arrival order
     * and the stream ends with exactly one {@link LlmChatStreamChunk.Done} unless
     * {@code cancellation} fires, in which case the stream may end abruptly.
     *
     * <p>The {@code listener} is invoked exactly once after the call ends —
     * successfully or with an error — with the verbatim provider wire bodies.
     * Use {@link LlmCallListener#NOOP} to skip tracing.
     */
    void chatStreaming(LlmChatGatewayRequest request,
                       Consumer<LlmChatStreamChunk> handler,
                       Cancellation cancellation,
                       LlmCallListener listener);

    /** Convenience: no listener (NOOP). */
    default void chatStreaming(LlmChatGatewayRequest request,
                                Consumer<LlmChatStreamChunk> handler,
                                Cancellation cancellation) {
        chatStreaming(request, handler, cancellation, LlmCallListener.NOOP);
    }

    /** Convenience: no cancellation, no listener. */
    default void chatStreaming(LlmChatGatewayRequest request, Consumer<LlmChatStreamChunk> handler) {
        chatStreaming(request, handler, Cancellation.none(), LlmCallListener.NOOP);
    }

    /**
     * A chat completion as one answer: waits for the whole stream and returns
     * its text, tool calls, finish reason and token counts. Routing, aliases
     * and fallbacks are those of {@link #chatStreaming}, which it runs on the
     * caller's thread. Cancellation and listener behave as there; a cancelled
     * call returns what had arrived, without a finish reason.
     */
    default LlmChatResponse chat(LlmChatGatewayRequest request, Cancellation cancellation, LlmCallListener listener) {
        LlmChatResponseCollector collector = new LlmChatResponseCollector();
        chatStreaming(request, collector::accept, cancellation, event -> {
            collector.onCall(event);
            listener.onCall(event);
        });
        return collector.response();
    }

    /** Convenience: no cancellation, no listener. */
    default LlmChatResponse chat(LlmChatGatewayRequest request) {
        return chat(request, Cancellation.none(), LlmCallListener.NOOP);
    }
}
