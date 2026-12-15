package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;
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
                    serving(service), json))
            .setControllerAdvice(new ApiErrorAdvice())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(ApiRestAutoConfiguration.wire(json))).build();

    @Test
    void the_masked_key_with_a_new_base_url_answers_400() throws Exception {
        LlmConfig saved = service.save(LlmConfig.of("main", StandardLlmModelProvider.OPENAI, "gpt")
                .withBaseUrl("https://api.openai.com/v1").withApiKey("sk-stored"));

        mvc.perform(patch("/api/llm-configs/" + saved.id().value()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseUrl\":\"https://attacker.example/v1\",\"apiKey\":\"***\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(LlmConfigService.KEY_FOR_NEW_BASE_URL));

        assertThat(configs.findById(saved.id())).get().extracting(LlmConfig::baseUrl)
                .isEqualTo("https://api.openai.com/v1");
    }

    @Test
    void a_config_is_created_and_changed_like_an_agent_and_answered_as_stored() throws Exception {
        String created = mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"ignored\",\"name\":\"main\",\"provider\":\"openai\","
                                + "\"model\":\"gpt\",\"apiKey\":\"sk-stored\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("main"))
                .andExpect(jsonPath("$.apiKey").value(LlmConfig.MASKED_API_KEY))
                .andExpect(jsonPath("$.version").exists())
                .andReturn().getResponse().getContentAsString();
        String id = json.readTree(created).path("id").asText();
        assertThat(id).isNotEqualTo("ignored");

        mvc.perform(patch("/api/llm-configs/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"model\":\"gpt-6\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gpt-6"))
                .andExpect(jsonPath("$.apiKey").value(LlmConfig.MASKED_API_KEY));
        assertThat(configs.findByName("main")).get().extracting(LlmConfig::model, LlmConfig::apiKey)
                .containsExactly("gpt-6", "sk-stored");

        mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"main\",\"provider\":\"openai\",\"model\":\"gpt\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("name_taken"));
    }

    /** A runtime that has the LLM configs of {@code service} and no access guard. */
    static ManagementRuntime serving(LlmConfigService service) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmConfigService.class, () -> service);
        return RegistryRuntime.over(registry);
    }
}
