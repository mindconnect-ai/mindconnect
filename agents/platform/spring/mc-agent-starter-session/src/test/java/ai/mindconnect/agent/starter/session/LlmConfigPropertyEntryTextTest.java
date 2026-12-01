package ai.mindconnect.agent.starter.session.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** An LLM config read from properties, printed into a log line or an exception message, carries no API key. */
class LlmConfigPropertyEntryTextTest {

    @Test
    void the_api_key_is_not_in_the_text_of_an_entry() {
        LlmConfigPropertyReader.Entry entry = new LlmConfigPropertyReader.Entry("openai", "gpt-6-luna", null,
                "sk-key-value", null, null, null, null, null, null, null, null, null, null);

        assertThat(entry.toString()).contains("gpt-6-luna").doesNotContain("sk-key-value");
    }
}
