package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The access dialog of a configured config opens for its name as one path segment, however the name is spelt. */
class LlmConfigDetailAccessUrlTest {

    @Test
    void a_name_with_a_space_a_slash_and_an_umlaut_is_one_encoded_segment() throws Exception {
        LlmConfig config = LlmConfig.of("Team/Ü config", StandardLlmModelProvider.OPENAI, "gpt-6");

        String detail = new ObjectMapper().writeValueAsString(new LlmConfigDetailComponent(config, true).render());

        assertThat(detail).contains("\"/admin/api/access/llm-configs/Team%2F%C3%9C%20config\"");
    }
}
