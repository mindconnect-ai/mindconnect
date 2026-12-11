package ai.mindconnect.agent.plugin.llmtrace.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.jackson.plugin.JacksonPlugin;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Documents as the stores hold them today read back equal and are written in the very same shape. */
class StoredJsonTest {

    private static final Instant CREATED = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant UPDATED = Instant.parse("2026-01-03T04:05:06.789Z");

    private final ObjectMapper json = runtimeMapper();

    /** The mapper of a runtime: the one every store of an installation writes with. */
    private static ObjectMapper runtimeMapper() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new JacksonPlugin());
        registry.install(new IdJsonPlugin());
        registry.start();
        return registry.get(ObjectMapper.class);
    }

    @Test
    void a_trace_keeps_its_stored_form_with_its_context() throws IOException {
        assertStoredForm("llm-call-trace", new LlmCallTrace(TraceId.of("trace-1"),
                new TraceContext(SessionId.of("s-1"), TurnId.of("turn-2"), TurnId.of("turn-1"), 1, "web-researcher"),
                CREATED, 1234L, "default", "gpt-4o", 100, 20, 60, 5, "stop", "{\"model\":\"gpt-4o\"}",
                List.of("data: one", "data: two"), new LlmCallEvent.ResponseSummary("Hello", List.of()),
                null, null));
    }

    @Test
    void a_trace_stored_before_the_token_shares_were_kept_reads_with_shares_of_zero() throws IOException {
        String stored;
        try (InputStream in = getClass().getResourceAsStream("/stored/llm-call-trace-before-token-shares.json")) {
            stored = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        }

        LlmCallTrace read = json.readValue(stored, LlmCallTrace.class);

        assertThat(read.promptTokens()).isEqualTo(100);
        assertThat(read.cachedPromptTokens()).isZero();
        assertThat(read.reasoningTokens()).isZero();
    }

    /**
     * Reads the stored document, compares it with what it stands for, and writes it again: the
     * same text, so no field is renamed, added, lost or moved.
     */
    private void assertStoredForm(String name, Object expected) throws IOException {
        String stored;
        try (InputStream in = getClass().getResourceAsStream("/stored/" + name + ".json")) {
            stored = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
        Object read = json.readValue(stored, expected.getClass());
        assertThat(read).isEqualTo(expected);
        assertThat(json.writeValueAsString(read)).isEqualTo(stored);
    }
}
