package ai.mindconnect.agent.trace.domain;


import java.time.Instant;

/**
 * An LLM call as a list shows it: who called what, when, how long, how many
 * tokens, how it ended — without the request and response payloads that
 * make a full {@link LlmCallTrace} hundreds of kilobytes. The trace itself
 * is a header; a header is not a trace.
 */
public interface LlmCallTraceHeader {

    ai.mindconnect.agent.trace.domain.TraceId id();

    TraceContext context();

    Instant startedAt();

    long durationMs();

    String llmConfigName();

    String modelName();

    int promptTokens();

    int completionTokens();

    /** The part of {@link #promptTokens} read from the provider's cache, what a cached rate prices. */
    int cachedPromptTokens();

    /** The part of {@link #completionTokens} the model spent thinking. */
    int reasoningTokens();

    String finishReason();

    Integer errorStatus();
}
