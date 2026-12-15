package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.api.rest.config.HostJson;

import ai.mindconnect.llm.management.adapter.memory.CompositeLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/** A config of the application's configuration is listed by the REST API, and deleting it answers 409. */
class LlmConfigApiControllerReadOnlyTest {

    private final LlmConfig configured = LlmConfig.of("luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna").withApiKey("${OPENAI_API_KEY}");
    private final CompositeLlmConfigRepository configs = new CompositeLlmConfigRepository(
            InMemoryLlmConfigRepository.of(), new ReadOnlyLlmConfigRepository(List.of(configured)));
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new LlmConfigApiController(LlmConfigApiControllerKeyTest.serving(
            new DefaultLlmConfigService(configs, new InMemoryLlmPriceRepository(TenantScope.local()))),
            new com.fasterxml.jackson.databind.ObjectMapper()))
            .setControllerAdvice(new ApiErrorAdvice()).setMessageConverters(HostJson.converters()).build();

    @Test
    void the_config_is_listed_and_cannot_be_deleted() throws Exception {
        mvc.perform(get("/api/llm-configs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].apiKey").value(LlmConfig.MASKED_API_KEY));
        mvc.perform(delete("/api/llm-configs/" + configured.id().value()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("read_only"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("'luna' is read-only")));
        assertThat(configs.findByName("luna")).contains(configured);
    }
}
