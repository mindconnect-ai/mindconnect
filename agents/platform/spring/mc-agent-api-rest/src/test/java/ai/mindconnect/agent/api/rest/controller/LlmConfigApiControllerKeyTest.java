package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;

/** The masked key with a new base URL is the client's mistake: 400 with the reason, and nothing stored. */
class LlmConfigApiControllerKeyTest {

    private final InMemoryLlmConfigRepository configs = InMemoryLlmConfigRepository.of();
    private final DefaultLlmConfigService service = new DefaultLlmConfigService(configs,
            new InMemoryLlmPriceRepository(TenantScope.local()));
    private final ObjectMapper json = new ObjectMapper().registerModule(new LlmJsonModule());
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new LlmConfigApiController(
                    serving(service)))
            .setControllerAdvice(new ApiErrorAdvice())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();

    @Test
    void the_masked_key_with_a_new_base_url_answers_400() throws Exception {
        LlmConfig saved = service.save(LlmConfig.of("main", StandardLlmModelProvider.OPENAI, "gpt")
                .withBaseUrl("https://api.openai.com/v1").withApiKey("sk-stored"));

        mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(saved.withBaseUrl("https://attacker.example/v1")
                                .withApiKey(LlmConfig.MASKED_API_KEY))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(LlmConfigService.KEY_FOR_NEW_BASE_URL));

        assertThat(configs.findById(saved.id())).get().extracting(LlmConfig::baseUrl)
                .isEqualTo("https://api.openai.com/v1");
    }

    /** A runtime that has the LLM configs of {@code service} and no access guard. */
    static ManagementRuntime serving(LlmConfigService service) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmConfigService.class, () -> service);
        return RegistryRuntime.over(registry);
    }
}
