package ai.mindconnect.agent.api.rest.llm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiErrorAdvice;
import ai.mindconnect.agent.api.rest.controller.LlmConfigApiController;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.llm.management.service.DefaultLlmPriceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import okhttp3.OkHttpClient;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The rest of an LLM config over REST: its prices, the models its provider serves and the audio tests. No
 * provider is reached: a listing that cannot be asked for answers why, and the tests run on a stand-in.
 */
class LlmRestApiTest {

    private static final String PRICE = "{\"model\":\"gpt\",\"validFrom\":\"2026-01-01\",\"inputPerMillion\":1.5,"
            + "\"outputPerMillion\":6}";

    private final InMemoryLlmConfigRepository configs = InMemoryLlmConfigRepository.of();
    private final InMemoryLlmPriceRepository prices = new InMemoryLlmPriceRepository(TenantScope.local());
    private final DefaultLlmConfigService service = new DefaultLlmConfigService(configs, prices);
    private final ObjectMapper json = HostJson.MAPPER;
    private final MockMvc mvc;

    LlmRestApiTest() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmConfigService.class, () -> service);
        registry.provide(LlmPriceService.class, () -> new DefaultLlmPriceService(prices, configs));
        registry.provide(SecretResolver.class, () -> config -> config);
        registry.provide(LlmConfigTestService.class, () -> new LlmConfigTestService() {
            @Override
            public Result test(LlmConfig config, String message) {
                return Result.ok("pong", 1, 1, 5, "stop");
            }

            @Override
            public Result testTranscription(LlmConfig config, byte[] audio, String filename, String contentType) {
                return Result.ok(filename + " " + contentType + " " + audio.length, 0, 0, 7, "");
            }

            @Override
            public SpeechTest testSpeech(LlmConfig config, String text) {
                return "fail".equals(text) ? new SpeechTest(Result.error("no voice", 3), null, null)
                        : new SpeechTest(Result.ok(null, 0, 0, 9, ""), text.getBytes(StandardCharsets.UTF_8),
                                "audio/mpeg");
            }
        });
        ManagementRuntime runtime = RegistryRuntime.over(registry);
        mvc = MockMvcBuilders.standaloneSetup(new LlmPriceApiController(runtime),
                        new LlmModelApiController(runtime, new StaticListableBeanFactory().getBeanProvider(OkHttpClient.class), json),
                        new LlmConfigApiController(runtime, json))
                .setControllerAdvice(new ApiErrorAdvice())
                .setMessageConverters(HostJson.converters()).build();
    }

    private LlmConfig saved(String name) {
        return service.save(LlmConfig.of(name, StandardLlmModelProvider.OPENAI, "gpt")
                .withBaseUrl("https://api.openai.com/v1").withApiKey("sk-stored"));
    }

    @Test
    void aPriceIsAddedReplacedAndRemovedAndBelongsToItsConfig() throws Exception {
        String main = saved("main").id().value();
        String other = saved("other").id().value();

        String created = mvc.perform(post("/api/llm-configs/{id}/prices", main)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("gpt"))
                .andExpect(jsonPath("$.validFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.inputPerMillion").value(1.5))
                .andReturn().getResponse().getContentAsString();
        String priceId = JsonPath.read(created, "$.id");

        mvc.perform(get("/api/llm-configs/{id}/prices", main))
                .andExpect(jsonPath("$.data[*].id", Matchers.contains(priceId)));
        mvc.perform(get("/api/llm-configs/{id}/prices", other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/llm-configs/{id}/prices/{price}", other, priceId)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/llm-configs/{id}/prices/{price}", other, priceId)).andExpect(status().isNotFound());

        mvc.perform(put("/api/llm-configs/{id}/prices/{price}", main, priceId)
                        .contentType(MediaType.APPLICATION_JSON).content(PRICE.replace("1.5", "2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(priceId))
                .andExpect(jsonPath("$.inputPerMillion").value(2));
        mvc.perform(post("/api/llm-configs/{id}/prices", main).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"validFrom\":\"2026-01-01\",\"inputPerMillion\":1,\"outputPerMillion\":1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));

        mvc.perform(delete("/api/llm-configs/{id}/prices/{price}", main, priceId)).andExpect(status().isNoContent());
        mvc.perform(get("/api/llm-configs/{id}/prices", main)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/llm-configs/{id}/prices", "none")).andExpect(status().isNotFound());
    }

    @Test
    void aListingThatCannotBeAskedForAnswersWhyAndTheStoredKeyGoesToItsOwnBaseUrlOnly() throws Exception {
        String main = saved("main").id().value();

        mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"openai\",\"baseUrl\":\"https://attacker.example/v1\","
                                + "\"apiKey\":\"***\",\"configId\":\"" + main + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.error", Matchers.containsString("only sent to the saved base URL")))
                .andExpect(jsonPath("$.models.length()").value(0));
        mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"openai\",\"apiKey\":\"${OPENAI_API_KEY}\"}"))
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.error", Matchers.containsString("Save it first")));
        mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"lm-studio\",\"baseUrl\":\"http://localhost:9\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
        mvc.perform(post("/api/llm-configs/models").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/llm-configs/{id}/models", "none")).andExpect(status().isNotFound());
    }

    @Test
    void aRecordingIsTranscribedAndAMessageSpokenOrTheFailureAnswered() throws Exception {
        String main = saved("main").id().value();

        mvc.perform(post("/api/llm-configs/{id}/test-transcription", main).param("filename", "hello.webm")
                        .contentType("audio/webm").content(new byte[] {1, 2, 3}))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.text").value("hello.webm audio/webm 3"));
        mvc.perform(post("/api/llm-configs/{id}/test-speech", main).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hello\"}"))
                .andExpect(status().isOk()).andExpect(content().contentType("audio/mpeg"))
                .andExpect(content().bytes("hello".getBytes(StandardCharsets.UTF_8)));
        mvc.perform(post("/api/llm-configs/{id}/test-speech", main).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"fail\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error").value("no voice"));
    }
}
