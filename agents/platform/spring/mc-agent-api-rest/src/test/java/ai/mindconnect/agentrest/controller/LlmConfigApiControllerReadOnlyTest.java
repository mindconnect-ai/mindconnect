package ai.mindconnect.agentrest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agentrest.service.LlmConfigTestService;
import ai.mindconnect.llm.adapter.composite.CompositeLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.gateway.service.LlmConfigService;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** A config of the application's configuration is listed by the REST API, and deleting it answers 409. */
class LlmConfigApiControllerReadOnlyTest {

    private final LlmConfig configured = LlmConfig.builder().name("luna").provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-6-luna").apiKey("${OPENAI_API_KEY}").build();
    private final CompositeLlmConfigRepository configs = new CompositeLlmConfigRepository(
            InMemoryLlmConfigRepository.of(), new ReadOnlyLlmConfigRepository(List.of(configured)));
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new LlmConfigApiController(configs,
            mock(LlmConfigTestService.class), new LlmConfigService(configs, null)))
            .setControllerAdvice(new ConflictAdvice()).build();

    @Test
    void the_config_is_listed_and_cannot_be_deleted() throws Exception {
        mvc.perform(get("/api/llm-configs")).andExpect(status().isOk());
        mvc.perform(delete("/api/llm-configs/" + configured.id().value()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("READ_ONLY"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("'luna' is read-only")));
        assertThat(configs.findByName("luna")).contains(configured);
    }
}
