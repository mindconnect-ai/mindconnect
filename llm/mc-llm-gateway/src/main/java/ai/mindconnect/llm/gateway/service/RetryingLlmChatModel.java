package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.model.api.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.LlmTransientException;
import ai.mindconnect.llm.management.api.domain.RetryConfig;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Retries a call that failed with an {@link LlmTransientException} with exponential
 * backoff from {@link RetryConfig#baseBackoffMillis()}, capped by
 * {@link RetryConfig#maxAttempts()}; a positive {@code Retry-After} from the server
 * wins over the computed delay. A retry is only safe while no chunk has reached the
 * caller's handler, otherwise a partial response would be duplicated, so a one-way
 * latch commits the call at the first chunk and a later transient error is rethrown.
 * The policy is the config's, read here in the gateway, so the model never sees it.
 */
final class RetryingLlmChatModel implements LlmChatModelCall {

    private static final Logger log = LoggerFactory.getLogger(RetryingLlmChatModel.class);

    private final LlmChatModelCall delegate;

    RetryingLlmChatModel(LlmChatModelCall delegate) {
        this.delegate = delegate;
    }

    @Override
    public void chatStreaming(LlmConfig config, LlmModelEndpoint endpoint, LlmChatModelRequest request,
                              Consumer<LlmChatStreamChunk> handler,
                              Cancellation cancellation,
                              LlmCallListener listener) {
        // No retry policy on the config (null) → no retry at all: a single
        // attempt, transient errors propagate immediately. Retry only happens
        // when a config explicitly opts in with an enabled policy.
        RetryConfig policy = config.retry();
        int maxAttempts = (policy != null && policy.enabled()) ? policy.maxAttempts() : 1;

        int attempt = 0;
        while (true) {
            attempt++;
            // Latch: flips the first time we forward a chunk for THIS attempt.
            // Once any attempt has streamed content we must not retry.
            AtomicBoolean committed = new AtomicBoolean(false);
            Consumer<LlmChatStreamChunk> guarded = chunk -> {
                committed.set(true);
                handler.accept(chunk);
            };

            try {
                delegate.chatStreaming(config, endpoint, request, guarded, cancellation, listener);
                return; // completed (possibly after streaming) — done
            } catch (LlmTransientException te) {
                if (committed.get() || attempt >= maxAttempts || cancellation.isCancelled()) {
                    // Out of attempts is the state an admin needs to see by
                    // itself: it is the moment the call either falls back to
                    // another model or fails outright.
                    if (!committed.get() && !cancellation.isCancelled() && maxAttempts > 1) {
                        log.warn("LLM {} exhausted after {} attempt(s) for config '{}' (model {}) — no attempt left",
                                te.status() == 429 ? "rate limit (HTTP 429)" : "transient error HTTP " + te.status(),
                                maxAttempts, config.name(), config.model());
                    }
                    throw te;
                }
                long backoff = policy.backoffForAttempt(attempt, te.retryAfterMillis());
                log.warn("LLM {} for config '{}' (model {}), attempt {}/{} — retrying in {} ms ({})",
                        te.status() == 429 ? "rate limit (HTTP 429)" : "transient error HTTP " + te.status(),
                        config.name(), config.model(), attempt, maxAttempts, backoff,
                        te.retryAfterMillis() > 0 ? "provider Retry-After" : "exponential backoff");
                sleep(backoff, te.status());
            }
        }
    }

    private static void sleep(long millis, int status) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new LlmTransientException(status, 0,
                    "Interrupted while backing off after HTTP " + status);
        }
    }
}
