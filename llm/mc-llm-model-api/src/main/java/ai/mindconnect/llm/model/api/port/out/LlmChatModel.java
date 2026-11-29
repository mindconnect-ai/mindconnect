package ai.mindconnect.llm.model.api.port.out;

import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.LlmCallEvent;
import ai.mindconnect.llm.model.api.domain.LlmChatResponse;
import ai.mindconnect.llm.model.api.domain.LlmChatResponseCollector;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;

import java.util.function.Consumer;

/**
 * The connection to one provider's chat API. It speaks the protocol and nothing
 * else: where to send and with which key come in the {@link LlmModelEndpoint}, what
 * to ask comes resolved in the {@link LlmChatModelRequest}; configs, aliases,
 * fallbacks, retries and rate limits are the gateway's. Streaming is the only mode
 * — the caller decides whether to surface tokens in real time or fold them into one
 * response.
 */
public interface LlmChatModel {

    /**
     * Streams a chat completion: chunks arrive in order and a completed stream ends
     * with exactly one {@link LlmChatStreamChunk.Done}. When the cancellation flips, the
     * chat model aborts the connection and returns promptly, so the handler may see a
     * partial delta and no {@code Done}. The listener is invoked exactly once after
     * the call ends, successfully or not, with the verbatim wire bodies; its
     * exceptions are swallowed, because a broken trace must never tear down the chat.
     */
    void chatStreaming(LlmModelEndpoint endpoint, LlmChatModelRequest request,
                       Consumer<LlmChatStreamChunk> handler,
                       Cancellation cancellation,
                       LlmCallListener listener);

    /**
     * Blocking request/response wrapper around {@link #chatStreaming}: streams
     * the call on the caller's thread, joins every {@link LlmChatStreamChunk.TextDelta}
     * into one string and returns once the {@link LlmChatStreamChunk.Done} frame
     * arrives. The tool calls are the ones the model reassembled for its
     * {@link LlmCallEvent} — parsed there, with the runtime's JSON mapper, so
     * this port needs none of its own. Thinking blocks are dropped; only the
     * streaming tool loop replays them.
     *
     * <p>Default-implemented so a chat model overrides it only when it has a
     * cheaper, truly non-streaming endpoint. Cancellation and listener
     * semantics match {@link #chatStreaming}.
     */
    default LlmChatResponse chat(LlmModelEndpoint endpoint, LlmChatModelRequest request,
                                 Cancellation cancellation,
                                 LlmCallListener listener) {
        LlmChatResponseCollector collector = new LlmChatResponseCollector();
        chatStreaming(endpoint, request, collector::accept, cancellation, event -> {
            collector.onCall(event);
            if (listener != null) listener.onCall(event);
        });
        return collector.response();
    }

    /**
     * Without a cancellation handle and with a no-op listener, for probes, tests and
     * one-off checks; a caller that can be cancelled plumbs a real
     * {@link Cancellation} through the four-argument form.
     */
    default LlmChatResponse chat(LlmModelEndpoint endpoint, LlmChatModelRequest request) {
        return chat(endpoint, request, Cancellation.none(), LlmCallListener.NOOP);
    }
}
