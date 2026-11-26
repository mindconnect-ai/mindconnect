package ai.mindconnect.llm.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigId;
import ai.mindconnect.llm.management.api.domain.NamedLlmProvider;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;

class LlmProviderJsonTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule());

    @Test
    void oneOfOursIsWrittenAsItsIdAndReadBackAsTheSameConstant() throws Exception {
        LlmConfig config = LlmConfig.claude("claude", "claude-opus", "${ANTHROPIC_API_KEY}");

        String json = mapper.writeValueAsString(config);
        LlmConfig read = mapper.readValue(json, LlmConfig.class);

        assertThat(json).contains("\"provider\":\"ANTHROPIC\"");
        assertThat(read.provider()).isSameAs(StandardLlmProvider.ANTHROPIC);
    }

    @Test
    void aProviderOfOnesOwnKeepsItsId() throws Exception {
        LlmConfig config = new LlmConfig(LlmConfigId.of("c1"), "mine", new NamedLlmProvider("MY_CLOUD"), "m",
                "https://my.cloud", "key", 0.7, 1024, java.util.Map.of(), null, false, null, null, null, null, null);

        String json = mapper.writeValueAsString(config);
        LlmConfig read = mapper.readValue(json, LlmConfig.class);

        assertThat(json).contains("\"provider\":\"MY_CLOUD\"");
        assertThat(read.provider()).isEqualTo(new NamedLlmProvider("MY_CLOUD"));
    }
}
