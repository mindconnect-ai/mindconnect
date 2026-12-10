package ai.mindconnect.llm.model.port.out;

import ai.mindconnect.llm.model.domain.LlmCallEvent;

/**
 * Called once per provider call after the adapter has finished, successfully or
 * not; the chat model knows nothing about what the listener does with the event. It
 * runs on the chat model's worker thread, so long-running work such as database writes
 * should be queued, and it must not throw: the adapter swallows the exception,
 * because a broken trace must never break the chat.
 */
@FunctionalInterface
public interface LlmCallListener {

    /** Called exactly once per {@code chatStreaming(...)} invocation. */
    void onCall(LlmCallEvent event);

    /** For callers that do not trace. */
    LlmCallListener NONE = event -> {};
}
