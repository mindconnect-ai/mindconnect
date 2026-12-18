package ai.mindconnect.llm.model.standard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;

/** What a 429 says once it reaches the log or an error message. */
class LlmHttpErrorsTest {

    private static final String CLAUDE = "claude-sonnet-4-6";

    @Test
    void aRateLimitMessageNamesTheModelAndTheWait() {
        String message = LlmHttpError.transientMessage("Anthropic", CLAUDE, 429, 20_000);

        assertThat(message)
                .contains("rate limit (HTTP 429)")
                .contains("claude-sonnet-4-6")
                .contains("Retry-After 20 s");
    }

    @Test
    void aMissingRetryAfterIsSaidSoRatherThanShownAsZero() {
        assertThat(LlmHttpError.transientMessage("Anthropic", CLAUDE, 429, 0))
                .contains("no Retry-After hint")
                .doesNotContain("0 ms");
    }

    @Test
    void anOverloadedProviderIsNotCalledARateLimit() {
        assertThat(LlmHttpError.transientMessage("Anthropic", CLAUDE, 529, 0))
                .contains("overloaded (HTTP 529)");
    }

    @Test
    void theProviderBodyIsFlattenedToOneLineAndBounded() {
        assertThat(LlmHttpError.compact("{\n  \"error\": \"rate_limit\"\n}"))
                .isEqualTo("{ \"error\": \"rate_limit\" }");
        assertThat(LlmHttpError.compact(null)).isEqualTo("(no body)");

        String long_ = "x".repeat(LlmHttpError.MAX_BODY_CHARS + 50);
        assertThat(LlmHttpError.compact(long_))
                .hasSizeLessThan(long_.length())
                .endsWith("chars)");
    }

    @Test
    void aRateLimitLogNamesTheModelTheWaitAndWhatTheProviderSaid() {
        RecordingLogger log = new RecordingLogger();

        LlmHttpError.logHttpError(log, "Anthropic", CLAUDE, 429, "10", "{\"error\":\"slow down\"}");

        assertThat(log.rendered())
                .contains("LLM RATE LIMIT (HTTP 429)")
                .contains("claude-sonnet-4-6")
                .contains("Retry-After 10 s")
                .contains("slow down");
    }

    @Test
    void aRateLimitWithoutABodySaysSo() {
        RecordingLogger log = new RecordingLogger();

        LlmHttpError.logHttpError(log, "Anthropic", CLAUDE, 429, null, "");

        assertThat(log.rendered())
                .contains("no Retry-After hint")
                .contains("(no body)");
    }

    @Test
    void aRejectedKeyIsAnErrorOfTheProvider_thatIsNotRetried() {
        RuntimeException failure = LlmHttpError.failure(new RecordingLogger(), "Anthropic", CLAUDE, 401, null,
                "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\"}}");

        assertThat(failure).isInstanceOf(ai.mindconnect.llm.model.domain.LlmProviderException.class)
                .isNotInstanceOf(ai.mindconnect.llm.model.domain.LlmTransientException.class)
                .hasMessage("Anthropic stream error: 401 (authentication_error)");
    }

    @Test
    void aRejectedKeyIsNoWarningHere_theFailureCarriesTheProvidersReasonToWhereItEndsTheTurn() {
        RecordingLogger log = new RecordingLogger();

        RuntimeException failure = LlmHttpError.failure(log, "Anthropic", CLAUDE, 401, null,
                "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}");

        assertThat(log.level).isEqualTo(Level.DEBUG);
        assertThat(failure).hasMessage("Anthropic stream error: 401 (invalid x-api-key)");
        assertThat(LlmHttpError.failure(log, "Anthropic", CLAUDE, 502, null, "<html>Bad gateway</html>"))
                .hasMessage("Anthropic stream error: 502");
        assertThat(LlmHttpError.reason("{\"error\":{\"message\":\"Incorrect key \\\"sk-...\\\"\"}}"))
                .contains("Incorrect key \"sk-...\"");
    }

    @Test
    void aRateLimitIsStillAWarning() {
        RecordingLogger log = new RecordingLogger();

        LlmHttpError.failure(log, "Anthropic", CLAUDE, 429, null, "");

        assertThat(log.level).isEqualTo(Level.WARN);
    }

    /** A minimal slf4j logger that keeps the one line it was given. */
    private static final class RecordingLogger extends LegacyAbstractLogger {

        private String message;
        private Object[] arguments;
        private Level level;

        String rendered() {
            return MessageFormatter.arrayFormat(message, arguments).getMessage();
        }

        @Override protected String getFullyQualifiedCallerName() { return null; }

        @Override
        protected void handleNormalizedLoggingCall(Level level,
                                                   Marker marker, String messagePattern,
                                                   Object[] arguments, Throwable throwable) {
            this.level = level;
            this.message = messagePattern;
            this.arguments = arguments;
        }

        @Override public boolean isTraceEnabled() { return false; }
        @Override public boolean isDebugEnabled() { return true; }
        @Override public boolean isInfoEnabled() { return true; }
        @Override public boolean isWarnEnabled() { return true; }
        @Override public boolean isErrorEnabled() { return true; }
    }
}
