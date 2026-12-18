package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.model.domain.LlmChatModelRequest;
import ai.mindconnect.llm.model.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmTransientException;
import ai.mindconnect.llm.management.domain.RetryPolicy;
import ai.mindconnect.llm.model.port.out.LlmCallListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Retries a call that failed with an {@link LlmTransientException} with exponential
 * backoff from {@link RetryPolicy#baseBackoffMillis()}, capped by
 * {@link RetryPolicy#maxAttempts()}; a positive {@code Retry-After} from the server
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
        RetryPolicy policy = config.retry();
        int maxAttempts = (policy != null && policy.enabled()) ? policy.maxAttempts() : 1;

        int attempt = 0;
        while (true) {
            attempt++;
            AtomicBoolean committed = new AtomicBoolean(false);
            Consumer<LlmChatStreamChunk> guarded = chunk -> {
                committed.set(true);
                handler.accept(chunk);
            };

            try {
                delegate.chatStreaming(config, endpoint, request, guarded, cancellation, listener);
                return;
            } catch (LlmTransientException te) {
                if (committed.get() || attempt >= maxAttempts || cancellation.isCancelled()) {
                    // Out of attempts is worth a warning: the call now falls back or fails.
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
