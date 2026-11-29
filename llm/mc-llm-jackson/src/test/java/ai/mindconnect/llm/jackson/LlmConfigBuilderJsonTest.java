package ai.mindconnect.llm.jackson;

import static org.assertj.core.api.Assertions.assertThat;

import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigType;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Each expected JSON was written by the provider factory {@code LlmConfig} had before the builder
 * replaced it ({@code openAi}, {@code claude}, {@code lmStudio}, …, {@code speechToText}), for the same
 * inputs, and compared against the builder while both existed: a config written the new way is stored
 * exactly as one written the old way.
 */
class LlmConfigBuilderJsonTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new LlmJsonModule());

    @Test
    void a_built_config_is_written_as_the_provider_factory_wrote_it() throws Exception {
        Map<LlmConfig, String> expected = new LinkedHashMap<>();
        expected.put(LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI).model("gpt-5.4-mini").apiKey("${OPENAI_API_KEY}").build(),
                "{\"id\":\"ID\",\"name\":\"gpt-5.4-mini\",\"provider\":\"OPENAI\",\"model\":\"gpt-5.4-mini\",\"baseUrl\":\"https://api.openai.com\",\"apiKey\":\"${OPENAI_API_KEY}\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("gpt").provider(StandardLlmModelProvider.OPENAI).model("gpt-5.4-mini").apiKey("sk-test").build(),
                "{\"id\":\"ID\",\"name\":\"gpt\",\"provider\":\"OPENAI\",\"model\":\"gpt-5.4-mini\",\"baseUrl\":\"https://api.openai.com\",\"apiKey\":\"sk-test\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("sonnet").provider(StandardLlmModelProvider.ANTHROPIC).model("claude-sonnet-4-6").apiKey("sk-ant").build(),
                "{\"id\":\"ID\",\"name\":\"sonnet\",\"provider\":\"ANTHROPIC\",\"model\":\"claude-sonnet-4-6\",\"baseUrl\":\"https://api.anthropic.com\",\"apiKey\":\"sk-ant\",\"defaultTemperature\":0.7,\"maxOutputTokens\":8192,\"additionalParams\":{},\"contextWindowTokens\":200000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("local").provider(StandardLlmModelProvider.LM_STUDIO).model("qwen").baseUrl("http://localhost:1234/v1").build(),
                "{\"id\":\"ID\",\"name\":\"local\",\"provider\":\"LM_STUDIO\",\"model\":\"qwen\",\"baseUrl\":\"http://localhost:1234/v1\",\"apiKey\":\"lm-studio\",\"defaultTemperature\":0.7,\"maxOutputTokens\":2048,\"additionalParams\":{},\"contextWindowTokens\":131072,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("llama").provider(StandardLlmModelProvider.OLLAMA).model("llama3").baseUrl("http://localhost:11434").build(),
                "{\"id\":\"ID\",\"name\":\"llama\",\"provider\":\"OLLAMA\",\"model\":\"llama3\",\"baseUrl\":\"http://localhost:11434\",\"apiKey\":\"ollama\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("azure").provider(StandardLlmModelProvider.AZURE_OPENAI).model("my-deployment").baseUrl("https://res.openai.azure.com").apiKey("az-key").build(),
                "{\"id\":\"ID\",\"name\":\"azure\",\"provider\":\"AZURE_OPENAI\",\"model\":\"my-deployment\",\"baseUrl\":\"https://res.openai.azure.com\",\"apiKey\":\"az-key\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":128000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("m").provider(StandardLlmModelProvider.MISTRAL).model("mistral-large").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"m\",\"provider\":\"MISTRAL\",\"model\":\"mistral-large\",\"baseUrl\":\"https://api.mistral.ai\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":128000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("d").provider(StandardLlmModelProvider.DEEPSEEK).model("deepseek-chat").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"d\",\"provider\":\"DEEPSEEK\",\"model\":\"deepseek-chat\",\"baseUrl\":\"https://api.deepseek.com\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":64000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("t").provider(StandardLlmModelProvider.TOGETHER).model("llama").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"t\",\"provider\":\"TOGETHER\",\"model\":\"llama\",\"baseUrl\":\"https://api.together.xyz\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("o").provider(StandardLlmModelProvider.OPENROUTER).model("x/y").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"o\",\"provider\":\"OPENROUTER\",\"model\":\"x/y\",\"baseUrl\":\"https://openrouter.ai/api\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("p").provider(StandardLlmModelProvider.PERPLEXITY).model("sonar").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"p\",\"provider\":\"PERPLEXITY\",\"model\":\"sonar\",\"baseUrl\":\"https://api.perplexity.ai\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":128000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("f").provider(StandardLlmModelProvider.FIREWORKS).model("fw").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"f\",\"provider\":\"FIREWORKS\",\"model\":\"fw\",\"baseUrl\":\"https://api.fireworks.ai/inference\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("x").provider(StandardLlmModelProvider.XAI).model("grok-4").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"x\",\"provider\":\"XAI\",\"model\":\"grok-4\",\"baseUrl\":\"https://api.x.ai\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":256000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("k2").provider(StandardLlmModelProvider.MOONSHOT).model("kimi-latest").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"k2\",\"provider\":\"MOONSHOT\",\"model\":\"kimi-latest\",\"baseUrl\":\"https://api.moonshot.ai\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":4096,\"additionalParams\":{},\"contextWindowTokens\":128000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("g").provider(StandardLlmModelProvider.GOOGLE_GEMINI).model("gemini-2.5-pro").apiKey("k").build(),
                "{\"id\":\"ID\",\"name\":\"g\",\"provider\":\"GOOGLE_GEMINI\",\"model\":\"gemini-2.5-pro\",\"baseUrl\":\"https://generativelanguage.googleapis.com\",\"apiKey\":\"k\",\"defaultTemperature\":0.7,\"maxOutputTokens\":8192,\"additionalParams\":{},\"contextWindowTokens\":1000000,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");
        expected.put(LlmConfig.builder().name("whisper").provider(StandardLlmModelProvider.OPENAI).model("whisper-1").apiKey("k").type(LlmConfigType.SPEECH_TO_TEXT).build(),
                "{\"id\":\"ID\",\"name\":\"whisper\",\"provider\":\"OPENAI\",\"model\":\"whisper-1\",\"baseUrl\":\"https://api.openai.com\",\"apiKey\":\"k\",\"defaultTemperature\":0.0,\"maxOutputTokens\":0,\"additionalParams\":{},\"contextWindowTokens\":null,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"SPEECH_TO_TEXT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}");

        for (Map.Entry<LlmConfig, String> entry : expected.entrySet()) {
            assertThat(withoutId(mapper.writeValueAsString(entry.getKey()))).isEqualTo(entry.getValue());
        }
    }

    @Test
    void a_config_stored_before_the_builder_loads_unchanged() throws Exception {
        String stored = "{\"id\":\"cfg-local\",\"name\":\"local\",\"provider\":\"LM_STUDIO\",\"model\":\"qwen\",\"baseUrl\":\"http://localhost:1234/v1\",\"apiKey\":\"lm-studio\",\"defaultTemperature\":0.7,\"maxOutputTokens\":2048,\"additionalParams\":{},\"contextWindowTokens\":131072,\"isAlias\":false,\"delegatesTo\":null,\"retry\":null,\"rateLimit\":null,\"type\":\"CHAT\",\"capabilities\":null,\"fallbackModels\":[],\"version\":null}";

        LlmConfig loaded = mapper.readValue(stored, LlmConfig.class);

        assertThat(mapper.writeValueAsString(loaded)).isEqualTo(stored);
        assertThat(loaded.model()).isEqualTo("qwen");
        assertThat(loaded.contextWindowTokens()).isEqualTo(131_072);
    }

    private static String withoutId(String json) {
        return json.replaceFirst("\"id\":\"[^\"]+\"", "\"id\":\"ID\"");
    }
}
