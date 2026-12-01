package ai.mindconnect.llm.jackson;

import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.domain.NamedLlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import java.util.Map;

class LlmModelProviderJsonTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule());

    @Test
    void oneOfOursIsWrittenAsItsIdAndReadBackAsTheSameConstant() throws Exception {
        LlmConfig config = LlmConfig.builder()
                .name("claude")
                .provider(StandardLlmModelProvider.ANTHROPIC)
                .model("claude-opus")
                .apiKey("${ANTHROPIC_API_KEY}")
                .build();

        String json = mapper.writeValueAsString(config);
        LlmConfig read = mapper.readValue(json, LlmConfig.class);

        assertThat(json).contains("\"provider\":\"ANTHROPIC\"");
        assertThat(read.provider()).isSameAs(StandardLlmModelProvider.ANTHROPIC);
    }

    @Test
    void aProviderOfOnesOwnKeepsItsId() throws Exception {
        LlmConfig config = new LlmConfig(LlmConfigId.of("c1"), "mine", new NamedLlmModelProvider("MY_CLOUD"), "m",
                "https://my.cloud", "key", 0.7, 1024, Map.of(), null, false, null, null, null, null, null, List.of(), null);

        String json = mapper.writeValueAsString(config);
        LlmConfig read = mapper.readValue(json, LlmConfig.class);

        assertThat(json).contains("\"provider\":\"MY_CLOUD\"");
        assertThat(read.provider()).isEqualTo(new NamedLlmModelProvider("MY_CLOUD"));
    }
}
