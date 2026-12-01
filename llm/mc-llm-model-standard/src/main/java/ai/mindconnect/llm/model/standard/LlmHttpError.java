package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.LlmProviderException;
import ai.mindconnect.llm.model.domain.LlmTransientException;
import org.slf4j.Logger;

/**
 * The one place every provider adapter turns a failed HTTP response into a log
 * line and an exception. It exists for the rate limit: a bare 429 says nothing
 * about which of a dozen configured models hit its limit or how long the provider
 * wants to wait, so every 429 and 529 is logged with the model and the
 * {@code Retry-After} hint. What happens next — a retry, a fallback, nothing — is
 * the gateway's to log, since only it knows the config. The provider's error body
 * is kept, flattened and truncated to one readable line.
 */
public final class LlmHttpError {

    /** How much of the provider's error body reaches the log. */
    static final int MAX_BODY_CHARS = 500;

    private LlmHttpError() {
    }

    /**
     * Logs a non-2xx provider response. Rate limits (429) and overload (529)
     * get the dedicated, greppable {@code LLM RATE LIMIT} /
     * {@code LLM OVERLOADED} form with the model and the wait hint; anything
     * else keeps the plain "call failed" shape.
     *
     * @param provider          the adapter's provider label, e.g. {@code "Anthropic"}
     * @param model             the model's name at the provider
     * @param retryAfterHeader  the response's {@code Retry-After} header, or {@code null}
     */
    public static void logHttpError(Logger log, String provider, String model,
                                    int status, String retryAfterHeader, String body) {
        if (!isTransient(status)) {
            log.warn("LLM call failed: HTTP {} from {} — model '{}' — body: {}",
                    status, provider, orUnknown(model), compact(body));
            return;
        }
        log.warn("{} from {} — model '{}'{} — provider said: {}",
                status == 429 ? "LLM RATE LIMIT (HTTP 429)" : "LLM OVERLOADED (HTTP " + status + ")",
                provider, orUnknown(model),
                retryAfterHint(parseRetryAfterMillis(retryAfterHeader)),
                compact(body));
    }

    /**
     * Logs a non-2xx provider response and returns the exception the chat model
     * throws for it: an {@link LlmTransientException} for a rate limit or an
     * overload, so the retry decorator can back off, an
     * {@link LlmProviderException} for anything else, which fails fast.
     */
    public static LlmProviderException failure(Logger log, String provider, String model,
                                           int status, String retryAfterHeader, String body) {
        logHttpError(log, provider, model, status, retryAfterHeader, body);
        if (isTransient(status)) {
            long retryAfterMillis = parseRetryAfterMillis(retryAfterHeader);
            return new LlmTransientException(status, retryAfterMillis,
                    transientMessage(provider, model, status, retryAfterMillis));
        }
        return new LlmProviderException(status, provider + " stream error: " + status);
    }

    /**
     * The message a {@link LlmTransientException} carries: the same facts as
     * the log line, minus the provider body, so the error that reaches a user
     * or a trace names the model that was limited rather than a bare status.
     */
    public static String transientMessage(String provider, String model, int status,
                                          long retryAfterMillis) {
        String what = status == 429 ? "rate limit" : "overloaded";
        return provider + " " + what + " (HTTP " + status + ") for model " + orUnknown(model)
                + retryAfterHint(retryAfterMillis);
    }

    /** {@code ", Retry-After 20 s"}, or a note that the provider gave no hint. */
    private static String retryAfterHint(long retryAfterMillis) {
        if (retryAfterMillis <= 0) return ", no Retry-After hint";
        return ", Retry-After " + (retryAfterMillis >= 1000
                ? (retryAfterMillis / 1000) + " s"
                : retryAfterMillis + " ms");
    }

    /** A rate limit or an overloaded provider: the two statuses worth a retry. */
    private static boolean isTransient(int status) {
        return status == 429 || status == 529;
    }

    /**
     * A {@code Retry-After} header, seconds as HTTP defines it, in millis; 0
     * when the header is absent, blank or not a number, and the caller's own
     * backoff schedule applies.
     */
    private static long parseRetryAfterMillis(String header) {
        if (header == null || header.isBlank()) return 0L;
        try {
            return (long) (Double.parseDouble(header.trim()) * 1000);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** The provider's body on one line, bounded — enough to see which quota was hit. */
    public static String compact(String body) {
        if (body == null || body.isBlank()) return "(no body)";
        String oneLine = body.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_BODY_CHARS
                ? oneLine
                : oneLine.substring(0, MAX_BODY_CHARS) + "… (" + oneLine.length() + " chars)";
    }

    private static String orUnknown(String model) {
        return model == null ? "?" : model;
    }
}
