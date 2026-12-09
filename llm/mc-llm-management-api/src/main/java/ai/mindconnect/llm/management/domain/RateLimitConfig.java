package ai.mindconnect.llm.management.domain;


/**
 * Per-config concurrency limit, enforced by the chat gateway to stay under a provider's
 * rate limit: at most {@link #maxConcurrentRequests} requests of that config run at once,
 * process-wide; excess callers block until a slot frees up.
 *
 * @param maxConcurrentRequests max in-flight requests for this config; min 1
 */
public record RateLimitConfig(
        int maxConcurrentRequests
) {
    public static final int DEFAULT_MAX_CONCURRENT_REQUESTS = 4;

    /** Normalises out-of-range values so a malformed config can't disable the limit. */
    public RateLimitConfig {
        if (maxConcurrentRequests < 1) maxConcurrentRequests = 1;
    }

    public static RateLimitConfig of(int maxConcurrentRequests) {
        return new RateLimitConfig(maxConcurrentRequests);
    }
}
